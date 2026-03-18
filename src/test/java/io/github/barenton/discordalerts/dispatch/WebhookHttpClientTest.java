package io.github.barenton.discordalerts.dispatch;

import io.github.barenton.discordalerts.config.DiscordAlertsConfig;
import io.github.barenton.discordalerts.config.RouteConfig;
import io.github.barenton.discordalerts.config.WebhookConfig;
import io.github.barenton.discordalerts.format.DiscordPayload;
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
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WebhookHttpClientTest {
    private static final org.slf4j.Logger TEST_LOGGER = LoggerFactory.getLogger("discord-alerts-test");

    @Test
    void retriesRateLimitedResponsesUsingRetryAfter() {
        ScriptedHttpClient httpClient = new ScriptedHttpClient(
            new ResponseStep(429, Map.of("Retry-After", List.of("0.25")), "{\"retry_after\":0.25}"),
            new ResponseStep(204, Map.of(), "")
        );
        List<Long> delays = new ArrayList<>();
        WebhookHttpClient webhookHttpClient = new WebhookHttpClient(delays::add);

        WebhookDelivery delivery = webhookHttpClient.deliver(httpClient, config(), webhook(), payload(), TEST_LOGGER);

        assertTrue(delivery.success());
        assertEquals(2, httpClient.requestCount());
        assertEquals(List.of(250L), delays);
    }

    @Test
    void retriesTransientIoAndServerFailuresWithBoundedBackoff() {
        ScriptedHttpClient httpClient = new ScriptedHttpClient(
            new IOException("boom"),
            new ResponseStep(502, Map.of(), "bad gateway"),
            new ResponseStep(204, Map.of(), "")
        );
        List<Long> delays = new ArrayList<>();
        WebhookHttpClient webhookHttpClient = new WebhookHttpClient(delays::add);

        WebhookDelivery delivery = webhookHttpClient.deliver(httpClient, config(), webhook(), payload(), TEST_LOGGER);

        assertTrue(delivery.success());
        assertEquals(3, httpClient.requestCount());
        assertEquals(List.of(1_000L, 2_000L), delays);
    }

    @Test
    void doesNotRetryClientErrors() {
        ScriptedHttpClient httpClient = new ScriptedHttpClient(
            new ResponseStep(400, Map.of(), "bad request")
        );
        List<Long> delays = new ArrayList<>();
        WebhookHttpClient webhookHttpClient = new WebhookHttpClient(delays::add);

        WebhookDelivery delivery = webhookHttpClient.deliver(httpClient, config(), webhook(), payload(), TEST_LOGGER);

        assertFalse(delivery.success());
        assertEquals(1, httpClient.requestCount());
        assertTrue(delays.isEmpty());
    }

    private static DiscordAlertsConfig config() {
        return new DiscordAlertsConfig(
            true,
            "",
            1000,
            1,
            5_000,
            10_000,
            3_000,
            new RouteConfig("main", null, null, 3447003, "discord-alerts", false, null, null),
            Map.of("main", webhook()),
            Map.of()
        );
    }

    private static WebhookConfig webhook() {
        return new WebhookConfig("https://example.com/webhook", null, null);
    }

    private static DiscordPayload payload() {
        return new DiscordPayload(
            null,
            null,
            null,
            false,
            List.of(new DiscordPayload.DiscordEmbed("Title", "Description", 3447003, List.of(), "Footer", null))
        );
    }

    private record ResponseStep(int statusCode, Map<String, List<String>> headers, String body) {
    }

    private static final class ScriptedHttpClient extends HttpClient {
        private final Queue<Object> steps = new ArrayDeque<>();
        private final AtomicInteger requestCount = new AtomicInteger();

        private ScriptedHttpClient(Object... steps) {
            this.steps.addAll(List.of(steps));
        }

        int requestCount() {
            return requestCount.get();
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

        @SuppressWarnings("unchecked")
        @Override
        public <T> HttpResponse<T> send(HttpRequest request, HttpResponse.BodyHandler<T> responseBodyHandler) throws IOException {
            requestCount.incrementAndGet();
            Object step = steps.remove();
            if (step instanceof IOException exception) {
                throw exception;
            }

            ResponseStep responseStep = (ResponseStep) step;
            return (HttpResponse<T>) new ScriptedHttpResponse(
                request,
                responseStep.statusCode(),
                HttpHeaders.of(responseStep.headers(), (left, right) -> true),
                responseStep.body()
            );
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

    private record ScriptedHttpResponse(
        HttpRequest request,
        int statusCode,
        HttpHeaders headers,
        String body
    ) implements HttpResponse<String> {
        @Override
        public Optional<HttpResponse<String>> previousResponse() {
            return Optional.empty();
        }

        @Override
        public String body() {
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
