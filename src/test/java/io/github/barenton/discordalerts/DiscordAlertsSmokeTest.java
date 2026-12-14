package io.github.barenton.discordalerts;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.github.barenton.discordalerts.api.Alert;
import io.github.barenton.discordalerts.api.AlertSubmissionResult;
import io.github.barenton.discordalerts.config.DiscordAlertsConfigLoader;
import io.github.barenton.discordalerts.dispatch.RouteResolver;
import io.github.barenton.discordalerts.dispatch.WebhookHttpClient;
import io.github.barenton.discordalerts.format.DiscordEmbedFormatter;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DiscordAlertsSmokeTest {
    private static final org.slf4j.Logger TEST_LOGGER = LoggerFactory.getLogger("discord-alerts-test");
    private static final Duration DEFAULT_AWAIT_TIMEOUT = Duration.ofSeconds(2);

    @TempDir
    Path tempDir;

    @Test
    void rateLimitedDestinationKeepsOrderWhileAnotherMakesProgress() throws Exception {
        List<String> requests = new CopyOnWriteArrayList<>();
        try (
            var slow = new LocalWebhookServer((exchange, number) -> {
                requests.add(readBody(exchange).contains("first") ? "first" : "second");
                if (number == 1) {
                    sendResponse(exchange, 429, "", Map.of("Retry-After", "0.5"));
                } else {
                    sendResponse(exchange, 204, "", Map.of());
                }
            });
            var healthy = new LocalWebhookServer((exchange, number) -> {
                requests.add("independent");
                sendResponse(exchange, 204, "", Map.of());
            })
        ) {
            Path path = writeConfig(slow.url(), 3, 500, 1000, 2000);
            Files.writeString(path, Files.readString(path) + """
                [webhooks.healthy]
                url = "%s"
                [routes.independent]
                webhook = "healthy"
                """.formatted(healthy.url()));
            var runtime = createRuntime(path);
            runtime.initialize();
            try {
                runtime.send(testAlert("first"));
                runtime.send(testAlert("second"));
                runtime.send(Alert.builder("independent").build());
                awaitTrue(Duration.ofSeconds(4), () -> runtime.status().queueDepth() == 0, "both destinations");
                assertEquals(List.of("first", "independent", "first", "second"), requests);
                var metrics = runtime.status().metrics();
                assertEquals(3, metrics.delivered());
                assertEquals(1, metrics.retries());
                assertEquals(0, metrics.failed());
                assertTrue(metrics.lastSuccess() != null);
            } finally {
                runtime.shutdown();
            }
        }
    }

    @Test
    void excessiveRateLimitPreventsFurtherPostsAndCountsTerminalFailures() throws Exception {
        try (var server = new LocalWebhookServer((exchange, number) ->
            sendResponse(exchange, 429, "", Map.of("Retry-After", "86400")))) {
            var runtime = createRuntime(writeConfig(server.url(), 2, 500, 1000, 1000));
            runtime.initialize();
            try {
                runtime.send(testAlert("first"));
                runtime.send(testAlert("second"));
                awaitTrue(DEFAULT_AWAIT_TIMEOUT, () -> runtime.status().queueDepth() == 0, "cooldown rejection");
                assertEquals(1, server.requestCount());
                assertEquals(2, runtime.status().metrics().failed());
                assertEquals(0, runtime.status().metrics().retries());
            } finally {
                runtime.shutdown();
            }
        }
    }

    @Test
    void validationDoesNotCreateOrApplyConfiguration() throws IOException {
        Path path = tempDir.resolve("alerts.toml");
        var runtime = createRuntime(path);
        assertFalse(runtime.validate().success());
        assertFalse(Files.exists(path));
        Files.writeString(path, "enabled = false");
        assertTrue(runtime.reload().success());
        var status = runtime.status();
        writeConfig(path, "https://example.com/hook", 8, 500, 1000, 1000);
        assertTrue(runtime.validate().success());
        assertEquals(status, runtime.status());
        Files.writeString(path, "enabled = 1");
        assertFalse(runtime.validate().success());
        assertEquals(status, runtime.status());
    }

    @Test
    void deliversAlertToLiveWebhook() throws Exception {
        AtomicReference<String> requestBody = new AtomicReference<>();

        try (
            LocalWebhookServer server = new LocalWebhookServer((exchange, requestNumber) -> {
                requestBody.set(readBody(exchange));
                sendResponse(exchange, 204, "", Map.of());
            })
        ) {
            DiscordAlertsRuntime runtime = createRuntime(writeConfig(server.url(), 8, 500, 1_000, 1_000));
            try {
                runtime.initialize();
                runtime.send(testAlert("live-success"));

                awaitTrue(DEFAULT_AWAIT_TIMEOUT, () -> server.requestCount() == 1, "the live webhook request to be delivered");
                awaitTrue(DEFAULT_AWAIT_TIMEOUT, () -> runtime.status().queueDepth() == 0 && "none".equals(runtime.status().lastDeliveryError()), "delivery to finish cleanly");

                DiscordAlertsStatus status = runtime.status();
                assertEquals(0, status.queueDepth());
                assertEquals(0L, status.droppedAlerts());
                assertTrue(status.acceptingAlerts());
                assertTrue(status.configHealthy());
                assertEquals("healthy", status.runtimeHealth());
                assertTrue(requestBody.get() != null && requestBody.get().contains("live-success"));
            } finally {
                runtime.shutdown();
            }
        }
    }

    @Test
    void reportsInvalidWebhookUrlsInStatus() throws Exception {
        DiscordAlertsRuntime runtime = createRuntime(writeConfig("https://exa mple.com/webhook", 8, 500, 1_000, 1_000));
        try {
            runtime.initialize();
            assertEquals(AlertSubmissionResult.DISABLED, runtime.trySend(testAlert("invalid-url")));
            DiscordAlertsStatus status = runtime.status();
            assertEquals("config-error", status.runtimeHealth());
            assertTrue(status.configError().contains("webhooks.main.url"));
            assertFalse(status.configError().contains("exa mple"));
        } finally {
            runtime.shutdown();
        }
    }

    @Test
    void reportsTemporaryNetworkFailuresInStatus() throws Exception {
        DiscordAlertsRuntime runtime = createRuntime(writeConfig(
            "http://127.0.0.1:" + unusedPort() + "/webhook",
            8,
            250,
            500,
            1_000
        ));
        try {
            runtime.initialize();
            runtime.send(testAlert("connection-refused"));

            awaitTrue(Duration.ofSeconds(6), () -> runtime.status().lastDeliveryError().contains("Webhook delivery failed"), "the transient network failure");

            DiscordAlertsStatus status = runtime.status();
            assertEquals(0, status.queueDepth());
            assertTrue(status.acceptingAlerts());
            assertTrue(status.configHealthy());
            assertEquals("degraded", status.runtimeHealth());
        } finally {
            runtime.shutdown();
        }
    }

    @Test
    void retriesLiveRateLimitsAndRecovers() throws Exception {
        try (
            LocalWebhookServer server = new LocalWebhookServer((exchange, requestNumber) -> {
                if (requestNumber == 1) {
                    sendResponse(exchange, 429, "{\"retry_after\":0.05}", Map.of("Retry-After", "0.05"));
                    return;
                }
                sendResponse(exchange, 204, "", Map.of());
            })
        ) {
            DiscordAlertsRuntime runtime = createRuntime(writeConfig(server.url(), 8, 500, 1_000, 1_000));
            try {
                runtime.initialize();
                runtime.send(testAlert("rate-limited"));

                awaitTrue(Duration.ofSeconds(3), () -> server.requestCount() == 2, "the rate-limited retry sequence");
                awaitTrue(DEFAULT_AWAIT_TIMEOUT, () -> runtime.status().queueDepth() == 0 && "none".equals(runtime.status().lastDeliveryError()), "delivery to recover after rate limiting");

                DiscordAlertsStatus status = runtime.status();
                assertEquals("healthy", status.runtimeHealth());
                assertEquals(0L, status.droppedAlerts());
            } finally {
                runtime.shutdown();
            }
        }
    }

    @Test
    void dropsBurstTrafficWhenQueueCapacityIsExceeded() throws Exception {
        try (
            LocalWebhookServer server = new LocalWebhookServer((exchange, requestNumber) -> {
                try {
                    Thread.sleep(200L);
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                }
                sendResponse(exchange, 204, "", Map.of());
            })
        ) {
            DiscordAlertsRuntime runtime = createRuntime(writeConfig(server.url(), 2, 500, 2_000, 3_000));
            try {
                runtime.initialize();
                for (int index = 0; index < 20; index++) {
                    runtime.send(testAlert("burst-" + index));
                }

                awaitTrue(DEFAULT_AWAIT_TIMEOUT, () -> runtime.status().droppedAlerts() > 0, "the dispatcher to record dropped burst traffic");

                DiscordAlertsStatus status = runtime.status();
                assertTrue(status.queueDepth() <= status.queueCapacity());
                assertTrue(status.droppedAlerts() > 0);
                assertTrue(status.acceptingAlerts());
                assertTrue(status.configHealthy());
            } finally {
                runtime.shutdown();
            }
        }
    }

    @Test
    void reloadRoutesNewAlertsToTheUpdatedWebhookWhileDeliveryIsInFlight() throws Exception {
        CountDownLatch firstRequestStarted = new CountDownLatch(1);
        CountDownLatch releaseFirstRequest = new CountDownLatch(1);
        AtomicReference<String> firstRequestBody = new AtomicReference<>();
        AtomicReference<String> secondRequestBody = new AtomicReference<>();

        try (
            LocalWebhookServer firstServer = new LocalWebhookServer((exchange, requestNumber) -> {
                firstRequestBody.set(readBody(exchange));
                firstRequestStarted.countDown();
                try {
                    releaseFirstRequest.await(2, TimeUnit.SECONDS);
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                }
                sendResponse(exchange, 204, "", Map.of());
            });
            LocalWebhookServer secondServer = new LocalWebhookServer((exchange, requestNumber) -> {
                secondRequestBody.set(readBody(exchange));
                sendResponse(exchange, 204, "", Map.of());
            })
        ) {
            Path configPath = writeConfig(firstServer.url(), 8, 500, 1_000, 1_000);
            DiscordAlertsRuntime runtime = createRuntime(configPath);
            try {
                runtime.initialize();
                runtime.send(testAlert("reload-first"));
                assertTrue(firstRequestStarted.await(2, TimeUnit.SECONDS));

                assertEquals(AlertSubmissionResult.ACCEPTED, runtime.trySend(testAlert("queued-before-reload")));
                writeConfig(configPath, secondServer.url(), 8, 500, 1_000, 1_000);
                assertTrue(runtime.reload().success());

                runtime.send(testAlert("reload-second"));
                releaseFirstRequest.countDown();

                awaitTrue(
                    Duration.ofSeconds(4),
                    () -> firstServer.requestCount() == 2 && secondServer.requestCount() == 1 && runtime.status().queueDepth() == 0,
                    "both pre-reload and post-reload requests to complete"
                );

                DiscordAlertsStatus status = runtime.status();
                assertEquals("none", status.lastDeliveryError());
                assertTrue(status.configHealthy());
                assertTrue(firstRequestBody.get() != null && firstRequestBody.get().contains("queued-before-reload"));
                assertTrue(secondRequestBody.get() != null && secondRequestBody.get().contains("reload-second"));
            } finally {
                releaseFirstRequest.countDown();
                runtime.shutdown();
            }
        }
    }

    private DiscordAlertsRuntime createRuntime(Path configPath) {
        return new DiscordAlertsRuntime(
            TEST_LOGGER,
            new DiscordAlertsConfigLoader(configPath),
            new RouteResolver(),
            new DiscordEmbedFormatter(),
            new WebhookHttpClient()
        );
    }

    private Path writeConfig(String webhookUrl, int queueCapacity, int connectTimeoutMs, int requestTimeoutMs, int shutdownFlushTimeoutMs)
        throws IOException {
        Path configPath = tempDir.resolve(DiscordAlertsConfigLoader.CONFIG_FILE_NAME);
        writeConfig(configPath, webhookUrl, queueCapacity, connectTimeoutMs, requestTimeoutMs, shutdownFlushTimeoutMs);
        return configPath;
    }

    private void writeConfig(
        Path configPath,
        String webhookUrl,
        int queueCapacity,
        int connectTimeoutMs,
        int requestTimeoutMs,
        int shutdownFlushTimeoutMs
    ) throws IOException {
        Files.writeString(
            configPath,
            """
                enabled = true
                queue_capacity = %d
                connect_timeout_ms = %d
                request_timeout_ms = %d
                shutdown_flush_timeout_ms = %d

                [defaults]
                webhook = "main"
                footer = "discord-alerts"
                allowed_mentions = false

                [webhooks.main]
                url = "%s"

                [routes."alias"]
                color = 3447003
                """.formatted(queueCapacity, connectTimeoutMs, requestTimeoutMs, shutdownFlushTimeoutMs, webhookUrl),
            StandardCharsets.UTF_8
        );
    }

    private Alert testAlert(String message) {
        return Alert.builder("alias.created")
            .message(message)
            .build();
    }

    private int unusedPort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

    private static String readBody(HttpExchange exchange) throws IOException {
        return new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
    }

    private static void sendResponse(HttpExchange exchange, int statusCode, String body, Map<String, String> headers) throws IOException {
        headers.forEach((name, value) -> exchange.getResponseHeaders().add(name, value));

        if (body == null || body.isEmpty()) {
            exchange.sendResponseHeaders(statusCode, -1);
            return;
        }

        byte[] responseBytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(statusCode, responseBytes.length);
        try (OutputStream outputStream = exchange.getResponseBody()) {
            outputStream.write(responseBytes);
        }
    }

    private static void awaitTrue(Duration timeout, BooleanSupplier condition, String description) throws InterruptedException {
        long deadlineNanos = System.nanoTime() + timeout.toNanos();
        while (System.nanoTime() < deadlineNanos) {
            if (condition.getAsBoolean()) {
                return;
            }
            Thread.sleep(25L);
        }

        assertTrue(condition.getAsBoolean(), "Timed out waiting for " + description + ".");
    }

    private interface ExchangeHandler {
        void handle(HttpExchange exchange, int requestNumber) throws IOException;
    }

    private static final class LocalWebhookServer implements AutoCloseable {
        private static final String WEBHOOK_PATH = "/webhook";

        private final HttpServer server;
        private final ExecutorService executor;
        private final java.util.concurrent.atomic.AtomicInteger requestCount = new java.util.concurrent.atomic.AtomicInteger();

        private LocalWebhookServer(ExchangeHandler handler) throws IOException {
            this.server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            this.executor = Executors.newCachedThreadPool();
            server.setExecutor(executor);
            server.createContext(WEBHOOK_PATH, exchange -> {
                try {
                    handler.handle(exchange, requestCount.incrementAndGet());
                } finally {
                    exchange.close();
                }
            });
            server.start();
        }

        private String url() {
            return "http://" + server.getAddress().getHostString() + ":" + server.getAddress().getPort() + WEBHOOK_PATH;
        }

        private int requestCount() {
            return requestCount.get();
        }

        @Override
        public void close() {
            server.stop(0);
            executor.shutdownNow();
        }
    }
}
