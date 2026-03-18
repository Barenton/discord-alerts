package io.github.barenton.discordalerts.dispatch;

import io.github.barenton.discordalerts.DiscordAlertsRuntimeState;
import io.github.barenton.discordalerts.api.Alert;
import io.github.barenton.discordalerts.config.DiscordAlertsConfig;
import io.github.barenton.discordalerts.format.DiscordEmbedFormatter;
import io.github.barenton.discordalerts.format.DiscordPayload;
import java.util.Objects;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;

public final class AlertDispatcher {
    private static final long LOG_RATE_LIMIT_MS = 60_000L;
    private static final long QUEUE_POLL_TIMEOUT_MS = 500L;
    private static final long INTERRUPT_JOIN_TIMEOUT_MS = 250L;
    private static final String NO_DELIVERY_ERROR = "none";
    private static final String WORKER_THREAD_NAME = "discord-alerts-dispatcher";
    private static final String QUEUE_OVERFLOW_MESSAGE = "Discord alert queue is full; dropping new alerts.";

    private final Logger logger;
    private final AtomicReference<DiscordAlertsRuntimeState> stateRef;
    private final RouteResolver routeResolver;
    private final DiscordEmbedFormatter formatter;
    private final WebhookHttpClient webhookHttpClient;
    private final LinkedBlockingQueue<Alert> queue = new LinkedBlockingQueue<>();
    private final AtomicBoolean accepting = new AtomicBoolean(true);
    private final AtomicBoolean started = new AtomicBoolean(false);
    private final AtomicInteger queuedCount = new AtomicInteger();
    private final AtomicLong droppedCount = new AtomicLong();
    private final AtomicLong lastOverflowLogTime = new AtomicLong();
    private final AtomicLong lastDeliveryLogTime = new AtomicLong();
    private final AtomicReference<String> lastDeliveryError = new AtomicReference<>(NO_DELIVERY_ERROR);

    private volatile Thread workerThread;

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

    public void start() {
        if (!started.compareAndSet(false, true)) {
            return;
        }

        workerThread = Thread.ofPlatform()
            .name(WORKER_THREAD_NAME)
            .start(new AlertQueueWorker(this));
    }

    public void send(Alert alert) {
        Objects.requireNonNull(alert, "alert");

        DiscordAlertsConfig config = stateRef.get().config();
        if (!accepting.get() || !config.enabled() || !config.isDeliverable()) {
            return;
        }

        if (!reserveQueueSlot(config.queueCapacity())) {
            droppedCount.incrementAndGet();
            logRateLimited(lastOverflowLogTime, QUEUE_OVERFLOW_MESSAGE, null);
            return;
        }

        if (!accepting.get()) {
            releaseQueueSlot();
            return;
        }

        if (!queue.offer(alert)) {
            releaseQueueSlot();
            droppedCount.incrementAndGet();
            logRateLimited(lastOverflowLogTime, QUEUE_OVERFLOW_MESSAGE, null);
        }
    }

    public boolean isEnabled() {
        DiscordAlertsConfig config = stateRef.get().config();
        return accepting.get() && config.enabled() && config.isDeliverable();
    }

    public boolean acceptingAlerts() {
        return accepting.get();
    }

    public int queueDepth() {
        return queuedCount.get();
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
        accepting.set(false);
        Thread worker = workerThread;
        if (worker == null) {
            return;
        }

        try {
            worker.join(Math.max(flushTimeoutMs, 0L));
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return;
        }

        if (worker.isAlive()) {
            worker.interrupt();
            try {
                worker.join(INTERRUPT_JOIN_TIMEOUT_MS);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                return;
            }
        }

        if (worker.isAlive()) {
            logger.warn("Discord alerts dispatcher did not flush within {} ms; {} alert(s) remain queued.", flushTimeoutMs, queuedCount.get());
        }
    }

    void runLoop() {
        while (accepting.get() || queuedCount.get() > 0 || !queue.isEmpty()) {
            try {
                Alert alert = queue.poll(QUEUE_POLL_TIMEOUT_MS, TimeUnit.MILLISECONDS);
                if (alert == null) {
                    continue;
                }

                try {
                    processAlert(alert);
                } finally {
                    queuedCount.decrementAndGet();
                }
            } catch (RuntimeException exception) {
                String summary = "Unexpected dispatcher failure: " + exception.getMessage();
                lastDeliveryError.set(summary);
                logRateLimited(lastDeliveryLogTime, summary, exception);
            } catch (InterruptedException exception) {
                if (!accepting.get() && queue.isEmpty()) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
    }

    private void processAlert(Alert alert) {
        DiscordAlertsRuntimeState state = stateRef.get();
        DiscordAlertsConfig config = state.config();
        if (!config.enabled() || !config.isDeliverable()) {
            return;
        }

        RouteResolution resolution = routeResolver.resolve(config, alert.namespace());
        if (resolution.webhook() == null) {
            lastDeliveryError.set("No webhook configured for route `" + resolution.matchedNamespace() + "`.");
            return;
        }

        DiscordPayload payload = formatter.format(alert, resolution, config);
        if (!payload.isValid()) {
            lastDeliveryError.set("Formatted Discord payload was empty for namespace `" + alert.namespace() + "`.");
            return;
        }

        WebhookDelivery delivery = webhookHttpClient.deliver(state.httpClient(), config, resolution.webhook(), payload, logger);
        if (!delivery.success()) {
            lastDeliveryError.set(delivery.summary());
            logRateLimited(lastDeliveryLogTime, "Discord webhook delivery failed: " + delivery.summary(), null);
            return;
        }

        lastDeliveryError.set(NO_DELIVERY_ERROR);
    }

    private boolean reserveQueueSlot(int queueCapacity) {
        // The queue itself remains unbounded so reloads can swap config atomically without rebuilding queue state.
        while (true) {
            int current = queuedCount.get();
            if (current >= queueCapacity) {
                return false;
            }
            if (queuedCount.compareAndSet(current, current + 1)) {
                return true;
            }
        }
    }

    private void releaseQueueSlot() {
        queuedCount.decrementAndGet();
    }

    private void logRateLimited(AtomicLong lastLoggedAt, String message, Throwable throwable) {
        long now = System.currentTimeMillis();
        long previous = lastLoggedAt.get();
        if (now - previous < LOG_RATE_LIMIT_MS) {
            return;
        }
        if (lastLoggedAt.compareAndSet(previous, now)) {
            if (throwable == null) {
                logger.warn(message);
            } else {
                logger.warn(message, throwable);
            }
        }
    }
}
