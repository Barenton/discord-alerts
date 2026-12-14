package io.github.barenton.discordalerts.dispatch;

import io.github.barenton.discordalerts.DiscordAlertsRuntimeState;
import io.github.barenton.discordalerts.api.Alert;
import io.github.barenton.discordalerts.api.AlertSubmissionResult;
import io.github.barenton.discordalerts.config.DiscordAlertsConfig;
import io.github.barenton.discordalerts.config.RouteConfig;
import io.github.barenton.discordalerts.config.WebhookConfig;
import io.github.barenton.discordalerts.format.DiscordEmbedFormatter;
import java.io.IOException;
import java.net.CookieHandler;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AlertDispatcherTest {
    @Test
    void queueOverflowIncrementsDroppedCountWithoutBlocking() {
        AlertDispatcher dispatcher = new AlertDispatcher(
            LoggerFactory.getLogger("discord-alerts-test"),
            new AtomicReference<>(runtimeState(1, new NoOpHttpClient(204))),
            new RouteResolver(),
            new DiscordEmbedFormatter(),
            new WebhookHttpClient()
        );

        dispatcher.send(Alert.builder("alias.created").message("first").build());
        dispatcher.send(Alert.builder("alias.created").message("second").build());

        assertEquals(1, dispatcher.queueDepth());
        assertEquals(1L, dispatcher.droppedCount());
    }

    @Test
    void shutdownStopsAcceptingNewAlertsAndFlushesPendingQueue() {
        NoOpHttpClient httpClient = new NoOpHttpClient(204);
        AlertDispatcher dispatcher = new AlertDispatcher(
            LoggerFactory.getLogger("discord-alerts-test"),
            new AtomicReference<>(runtimeState(8, httpClient)),
            new RouteResolver(),
            new DiscordEmbedFormatter(),
            new WebhookHttpClient()
        );

        dispatcher.start();
        dispatcher.send(Alert.builder("alias.created").message("first").build());
        dispatcher.shutdown(1_500L);
        dispatcher.send(Alert.builder("alias.created").message("second").build());

        assertFalse(dispatcher.acceptingAlerts());
        assertEquals(0, dispatcher.queueDepth());
        assertEquals(1, httpClient.requests());
    }

    @Test
    void unmatchedNamespacesWithoutAResolvedWebhookAreDroppedQuietly() throws InterruptedException {
        NoOpHttpClient httpClient = new NoOpHttpClient(204);
        AlertDispatcher dispatcher = new AlertDispatcher(
            LoggerFactory.getLogger("discord-alerts-test"),
            new AtomicReference<>(runtimeState(
                8,
                httpClient,
                new RouteConfig(null, null, null, 3447003, "discord-alerts", false, null, null),
                Map.of("alias.created", new RouteConfig("main", null, null, null, null, null, null, null))
            )),
            new RouteResolver(),
            new DiscordEmbedFormatter(),
            new WebhookHttpClient()
        );

        dispatcher.start();
        assertEquals(AlertSubmissionResult.NO_ROUTE, dispatcher.trySend(Alert.builder("alias.deleted").build()));
        dispatcher.shutdown(1_500L);

        assertEquals(0, dispatcher.queueDepth());
        assertEquals(0, httpClient.requests());
        assertEquals("none", dispatcher.lastDeliveryError());
    }

    @Test
    void shutdownInterruptsInFlightDeliveryWithoutHanging() throws InterruptedException {
        BlockingHttpClient httpClient = new BlockingHttpClient();
        AlertDispatcher dispatcher = new AlertDispatcher(
            LoggerFactory.getLogger("discord-alerts-test"),
            new AtomicReference<>(runtimeState(8, httpClient)),
            new RouteResolver(),
            new DiscordEmbedFormatter(),
            new WebhookHttpClient()
        );

        dispatcher.start();
        dispatcher.send(Alert.builder("alias.created").message("first").build());
        assertTrue(httpClient.started().await(2, TimeUnit.SECONDS));

        long startedAt = System.nanoTime();
        dispatcher.shutdown(100L);
        long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt);

        assertFalse(dispatcher.acceptingAlerts());
        assertTrue(httpClient.interrupted());
        assertEquals(0, dispatcher.queueDepth());
        assertTrue(elapsedMs < 1_000L);
    }

    @Test
    @org.junit.jupiter.api.Timeout(5)
    void zeroTimeoutCancelsDeliveryAndDiscardsBacklog() throws InterruptedException {
        BlockingHttpClient http = new BlockingHttpClient();
        AlertDispatcher dispatcher = new AlertDispatcher(
            LoggerFactory.getLogger("discord-alerts-test"), new AtomicReference<>(runtimeState(2, http)),
            new RouteResolver(), new DiscordEmbedFormatter(), new WebhookHttpClient()
        );
        Alert alert = Alert.builder("alias.created").build();
        dispatcher.start();
        dispatcher.send(alert);
        assertTrue(http.started().await(2, TimeUnit.SECONDS));
        assertEquals(AlertSubmissionResult.ACCEPTED, dispatcher.trySend(alert));
        assertEquals(AlertSubmissionResult.QUEUE_FULL, dispatcher.trySend(alert));
        dispatcher.shutdown(0);
        assertTrue(http.interrupted());
        assertEquals(0, dispatcher.queueDepth());
        assertEquals(2L, dispatcher.droppedCount());
        assertEquals(AlertSubmissionResult.SHUTTING_DOWN, dispatcher.trySend(alert));
    }

    @Test
    void concurrentProducersCannotExceedCapacity() {
        AlertDispatcher dispatcher = new AlertDispatcher(
            LoggerFactory.getLogger("discord-alerts-test"), new AtomicReference<>(runtimeState(8, new NoOpHttpClient(204))),
            new RouteResolver(), new DiscordEmbedFormatter(), new WebhookHttpClient()
        );
        Alert alert = Alert.builder("alias.created").build();
        long accepted = java.util.stream.IntStream.range(0, 256).parallel()
            .filter(i -> dispatcher.trySend(alert) == AlertSubmissionResult.ACCEPTED)
            .count();
        assertEquals(8, accepted);
        assertEquals(8, dispatcher.queueDepth());
        assertEquals(248, dispatcher.droppedCount());
        dispatcher.shutdown(0);
        assertEquals(256, dispatcher.droppedCount());
    }

    private static DiscordAlertsRuntimeState runtimeState(int queueCapacity, HttpClient httpClient) {
        return runtimeState(
            queueCapacity,
            httpClient,
            new RouteConfig("main", null, null, 3447003, "discord-alerts", false, null, null),
            Map.of()
        );
    }

    private static DiscordAlertsRuntimeState runtimeState(
        int queueCapacity,
        HttpClient httpClient,
        RouteConfig defaults,
        Map<String, RouteConfig> routes
    ) {
        DiscordAlertsConfig config = new DiscordAlertsConfig(
            true,
            "",
            queueCapacity,
            1,
            5_000,
            10_000,
            3_000,
            defaults,
            Map.of("main", new WebhookConfig("https://example.com/webhook", null, null)),
            routes
        );
        return new DiscordAlertsRuntimeState(config, config.hasDeliveryTargets(), () -> httpClient);
    }

    private static final class NoOpHttpClient extends HttpClient {
        private final int statusCode;
        private final AtomicInteger requests = new AtomicInteger();

        private NoOpHttpClient(int statusCode) {
            this.statusCode = statusCode;
        }

        int requests() {
            return requests.get();
        }

        @Override
        public Optional<CookieHandler> cookieHandler() {
            return Optional.empty();
        }

        @Override
        public Optional<Duration> connectTimeout() {
            return Optional.empty();
        }

        @Override
        public Redirect followRedirects() {
            return Redirect.NEVER;
        }

        @Override
        public Optional<ProxySelector> proxy() {
            return Optional.empty();
        }

        @Override
        public SSLContext sslContext() {
            try {
                TrustManager[] trustManagers = new TrustManager[]{
                    new X509TrustManager() {
                        @Override
                        public void checkClientTrusted(X509Certificate[] chain, String authType) {
                        }

                        @Override
                        public void checkServerTrusted(X509Certificate[] chain, String authType) {
                        }

                        @Override
                        public X509Certificate[] getAcceptedIssuers() {
                            return new X509Certificate[0];
                        }
                    }
                };
                SSLContext context = SSLContext.getInstance("TLS");
                context.init(null, trustManagers, new SecureRandom());
                return context;
            } catch (Exception exception) {
                throw new IllegalStateException(exception);
            }
        }

        @Override
        public SSLParameters sslParameters() {
            return new SSLParameters();
        }

        @Override
        public Optional<java.net.Authenticator> authenticator() {
            return Optional.empty();
        }

        @Override
        public HttpClient.Version version() {
            return HttpClient.Version.HTTP_1_1;
        }

        @Override
        public Optional<Executor> executor() {
            return Optional.empty();
        }

        @Override
        public <T> HttpResponse<T> send(HttpRequest request, HttpResponse.BodyHandler<T> responseBodyHandler) throws IOException {
            requests.incrementAndGet();
            return new TestHttpResponse<>(request, statusCode, null);
        }

        @Override
        public <T> CompletableFuture<HttpResponse<T>> sendAsync(HttpRequest request, HttpResponse.BodyHandler<T> responseBodyHandler) {
            throw new UnsupportedOperationException();
        }

        @Override
        public <T> CompletableFuture<HttpResponse<T>> sendAsync(
            HttpRequest request,
            HttpResponse.BodyHandler<T> responseBodyHandler,
            HttpResponse.PushPromiseHandler<T> pushPromiseHandler
        ) {
            throw new UnsupportedOperationException();
        }
    }

    private static final class BlockingHttpClient extends HttpClient {
        private final CountDownLatch started = new CountDownLatch(1);
        private final AtomicBoolean interrupted = new AtomicBoolean();

        CountDownLatch started() {
            return started;
        }

        boolean interrupted() {
            return interrupted.get();
        }

        @Override
        public Optional<CookieHandler> cookieHandler() {
            return Optional.empty();
        }

        @Override
        public Optional<Duration> connectTimeout() {
            return Optional.empty();
        }

        @Override
        public Redirect followRedirects() {
            return Redirect.NEVER;
        }

        @Override
        public Optional<ProxySelector> proxy() {
            return Optional.empty();
        }

        @Override
        public SSLContext sslContext() {
            try {
                TrustManager[] trustManagers = new TrustManager[]{
                    new X509TrustManager() {
                        @Override
                        public void checkClientTrusted(X509Certificate[] chain, String authType) {
                        }

                        @Override
                        public void checkServerTrusted(X509Certificate[] chain, String authType) {
                        }

                        @Override
                        public X509Certificate[] getAcceptedIssuers() {
                            return new X509Certificate[0];
                        }
                    }
                };
                SSLContext context = SSLContext.getInstance("TLS");
                context.init(null, trustManagers, new SecureRandom());
                return context;
            } catch (Exception exception) {
                throw new IllegalStateException(exception);
            }
        }

        @Override
        public SSLParameters sslParameters() {
            return new SSLParameters();
        }

        @Override
        public Optional<java.net.Authenticator> authenticator() {
            return Optional.empty();
        }

        @Override
        public HttpClient.Version version() {
            return HttpClient.Version.HTTP_1_1;
        }

        @Override
        public Optional<Executor> executor() {
            return Optional.empty();
        }

        @Override
        public <T> HttpResponse<T> send(HttpRequest request, HttpResponse.BodyHandler<T> responseBodyHandler) throws InterruptedException {
            started.countDown();
            try {
                new CountDownLatch(1).await();
                throw new IllegalStateException("Unreachable.");
            } catch (InterruptedException exception) {
                interrupted.set(true);
                throw exception;
            }
        }

        @Override
        public <T> CompletableFuture<HttpResponse<T>> sendAsync(HttpRequest request, HttpResponse.BodyHandler<T> responseBodyHandler) {
            throw new UnsupportedOperationException();
        }

        @Override
        public <T> CompletableFuture<HttpResponse<T>> sendAsync(
            HttpRequest request,
            HttpResponse.BodyHandler<T> responseBodyHandler,
            HttpResponse.PushPromiseHandler<T> pushPromiseHandler
        ) {
            throw new UnsupportedOperationException();
        }
    }

    private record TestHttpResponse<T>(HttpRequest request, int statusCode, T body) implements HttpResponse<T> {
        @Override
        public HttpRequest request() {
            return request;
        }

        @Override
        public Optional<HttpResponse<T>> previousResponse() {
            return Optional.empty();
        }

        @Override
        public HttpHeaders headers() {
            return HttpHeaders.of(Map.of(), (a, b) -> true);
        }

        @Override
        public T body() {
            return body;
        }

        @Override
        public Optional<javax.net.ssl.SSLSession> sslSession() {
            return Optional.empty();
        }

        @Override
        public URI uri() {
            return request.uri();
        }

        @Override
        public HttpClient.Version version() {
            return HttpClient.Version.HTTP_1_1;
        }
    }
}
