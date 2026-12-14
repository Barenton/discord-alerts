package io.github.barenton.discordalerts.dispatch;

import io.github.barenton.discordalerts.DiscordAlertsRuntimeState;
import io.github.barenton.discordalerts.DiscordAlertsStatus.Metrics;
import io.github.barenton.discordalerts.api.Alert;
import io.github.barenton.discordalerts.api.AlertSubmissionResult;
import io.github.barenton.discordalerts.format.DiscordEmbedFormatter;
import io.github.barenton.discordalerts.format.DiscordPayload;
import java.net.http.HttpClient;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;

public final class AlertDispatcher {
    private static final long LOG_RATE_LIMIT_MS = 60_000L;
    private static final long INTERRUPT_JOIN_TIMEOUT_MS = 250L;
    private static final String NO_DELIVERY_ERROR = "none";
    private static final String WORKER_THREAD_NAME = "discord-alerts-dispatcher";
    private static final String QUEUE_OVERFLOW_MESSAGE = "Discord alert queue is full; dropping new alerts.";

    private final Logger logger;
    private final AtomicReference<DiscordAlertsRuntimeState> stateRef;
    private final RouteResolver routeResolver;
    private final DiscordEmbedFormatter formatter;
    private final WebhookHttpClient webhookHttpClient;

    private record Pending(Alert alert, RouteResolution resolution, DiscordAlertsRuntimeState state,
                           String destination, int attempt) {
        Pending retry() {
            return new Pending(alert, resolution, state, destination, attempt + 1);
        }
    }

    // Guard admission, draining and cancellation with the same lock. Never hold it during HTTP.
    private final ArrayDeque<Pending> queue = new ArrayDeque<>();
    private volatile boolean accepting = true;
    private boolean inFlight;
    private boolean cancelled;
    private final Map<String, Long> cooldowns = new HashMap<>();
    private volatile Metrics metrics = new Metrics(0, 0, 0, null);
    private Thread workerThread;

    // Only the worker creates, replaces or closes the client.
    private HttpClient client;
    private int connectTimeoutMs;

    private final AtomicLong droppedCount = new AtomicLong();
    private final AtomicLong lastOverflowLogTime = new AtomicLong();
    private final AtomicLong lastDeliveryLogTime = new AtomicLong();
    private final AtomicReference<String> lastDeliveryError = new AtomicReference<>(NO_DELIVERY_ERROR);

    public AlertDispatcher(
        Logger logger,
        AtomicReference<DiscordAlertsRuntimeState> stateRef,
        RouteResolver routeResolver,
        DiscordEmbedFormatter formatter,
        WebhookHttpClient webhookHttpClient
    ) {
        this.logger = Objects.requireNonNull(logger, "logger");
        this.stateRef = Objects.requireNonNull(stateRef, "stateRef");
        this.routeResolver = Objects.requireNonNull(routeResolver, "routeResolver");
        this.formatter = Objects.requireNonNull(formatter, "formatter");
        this.webhookHttpClient = Objects.requireNonNull(webhookHttpClient, "webhookHttpClient");
    }

    public synchronized void start() {
        if (workerThread == null && accepting) {
            workerThread = Thread.ofPlatform().name(WORKER_THREAD_NAME).daemon().start(this::runLoop);
        }
    }

    public void send(Alert alert) {
        trySend(alert);
    }

    public AlertSubmissionResult trySend(Alert alert) {
        Objects.requireNonNull(alert, "alert");
        if (!accepting) {
            return AlertSubmissionResult.SHUTTING_DOWN;
        }
        DiscordAlertsRuntimeState state = stateRef.get();
        if (!state.config().enabled()) {
            return AlertSubmissionResult.DISABLED;
        }
        RouteResolution resolution = routeResolver.resolve(state.config(), alert.namespace());
        if (resolution.webhook() == null) {
            return AlertSubmissionResult.NO_ROUTE;
        }
        synchronized (this) {
            if (!accepting) {
                return AlertSubmissionResult.SHUTTING_DOWN;
            }
            if (queueDepth() < state.config().queueCapacity()) {
                String url = resolution.webhook().url();
                int query = url.indexOf('?');
                String destination = query < 0 ? url : url.substring(0, query);
                queue.addLast(new Pending(alert, resolution, state, destination, 1));
                notifyAll();
                return AlertSubmissionResult.ACCEPTED;
            }
            droppedCount.incrementAndGet();
        }
        logRateLimited(lastOverflowLogTime, QUEUE_OVERFLOW_MESSAGE);
        return AlertSubmissionResult.QUEUE_FULL;
    }

    public boolean isEnabled() {
        return accepting && stateRef.get().enabled();
    }

    public boolean acceptingAlerts() {
        return accepting;
    }

    public synchronized int queueDepth() {
        return queue.size() + (inFlight ? 1 : 0);
    }

    public Metrics metrics() {
        return metrics;
    }

    public long droppedCount() {
        return droppedCount.get();
    }

    public String lastDeliveryError() {
        return lastDeliveryError.get();
    }

    public RouteResolution previewRoute(String namespace) {
        return routeResolver.resolve(stateRef.get().config(), namespace);
    }

    public void shutdown(long flushTimeoutMs) {
        Thread worker;
        synchronized (this) {
            accepting = false;
            worker = workerThread;
            if (flushTimeoutMs <= 0 || worker == null) {
                discardQueued();
            }
            notifyAll();
        }
        if (worker == null) {
            return;
        }
        try {
            if (flushTimeoutMs > 0) {
                worker.join(flushTimeoutMs);
            }
            if (worker.isAlive()) {
                discardQueued();
                worker.interrupt();
                worker.join(INTERRUPT_JOIN_TIMEOUT_MS);
                if (worker.isAlive()) {
                    logger.warn("Discord alerts worker is still stopping after the flush deadline.");
                }
            }
        } catch (InterruptedException exception) {
            discardQueued();
            worker.interrupt();
            Thread.currentThread().interrupt();
        }
    }

    private synchronized void discardQueued() {
        cancelled = true;
        droppedCount.addAndGet(queue.size());
        queue.clear();
    }

    private synchronized Pending next() throws InterruptedException {
        while (accepting || !queue.isEmpty()) {
            long now = System.nanoTime();
            cooldowns.values().removeIf(deadline -> deadline - now <= 0);
            long waitNanos = Long.MAX_VALUE;
            var iterator = queue.iterator();
            while (iterator.hasNext()) {
                Pending pending = iterator.next();
                Long deadline = cooldowns.get(pending.destination());
                if (deadline == null || deadline - now > TimeUnit.MILLISECONDS.toNanos(RetryPolicy.MAX_WAIT_MS)) {
                    iterator.remove();
                    inFlight = true;
                    return pending;
                }
                waitNanos = Math.min(waitNanos, deadline - now);
            }
            if (queue.isEmpty()) {
                wait();
            } else {
                TimeUnit.NANOSECONDS.timedWait(this, waitNanos);
            }
        }
        return null;
    }

    private void runLoop() {
        try {
            Pending pending;
            while ((pending = next()) != null) {
                try {
                    processAlert(pending);
                } catch (RuntimeException exception) {
                    String summary = "Unexpected dispatcher failure (" + exception.getClass().getSimpleName() + ")";
                    fail(summary);
                } finally {
                    synchronized (this) {
                        inFlight = false;
                    }
                }
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        } finally {
            if (client != null) {
                client.shutdownNow();
            }
        }
    }

    private void processAlert(Pending pending) {
        // Long rate limits fail fast. Do not send the next alert early to the same endpoint.
        if (cooldowns.containsKey(pending.destination())) {
            fail("Discord webhook is still rate limited (HTTP 429).");
            return;
        }
        Alert alert = pending.alert();
        RouteResolution resolution = pending.resolution();
        var config = pending.state().config();
        if (client == null || connectTimeoutMs != config.connectTimeoutMs()) {
            if (client != null) {
                client.shutdown();
            }
            client = pending.state().clientFactory().get();
            connectTimeoutMs = config.connectTimeoutMs();
        }
        DiscordPayload payload = formatter.format(alert, resolution, config);
        if (!payload.isValid()) {
            fail("Formatted Discord payload was empty for namespace `" + alert.namespace() + "`.");
            return;
        }

        if (pending.attempt() > 1) {
            metrics = new Metrics(metrics.delivered(), metrics.failed(), metrics.retries() + 1, metrics.lastSuccess());
        }
        WebhookDelivery delivery = webhookHttpClient.deliver(client, config, resolution.webhook(), payload, pending.attempt());
        if (delivery.success()) {
            metrics = new Metrics(metrics.delivered() + 1, metrics.failed(), metrics.retries(), Instant.now());
            lastDeliveryError.set(NO_DELIVERY_ERROR);
            return;
        }
        if (delivery.delayMs() > 0) {
            cooldowns.put(pending.destination(), System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(delivery.delayMs()));
        }
        if (delivery.shouldRetry(pending.attempt())) {
            synchronized (this) {
                if (!cancelled) {
                    // Keep the retry ahead of later alerts for this destination without consuming a second slot.
                    queue.addFirst(pending.retry());
                    inFlight = false;
                    return;
                }
            }
        }
        fail(delivery.summary());
    }

    private void fail(String summary) {
        metrics = new Metrics(metrics.delivered(), metrics.failed() + 1, metrics.retries(), metrics.lastSuccess());
        lastDeliveryError.set(summary);
        logRateLimited(lastDeliveryLogTime, summary);
    }

    private void logRateLimited(AtomicLong lastLoggedAt, String message) {
        long now = System.currentTimeMillis();
        long previous = lastLoggedAt.get();
        if (now - previous >= LOG_RATE_LIMIT_MS && lastLoggedAt.compareAndSet(previous, now)) {
            logger.warn(message);
        }
    }
}
