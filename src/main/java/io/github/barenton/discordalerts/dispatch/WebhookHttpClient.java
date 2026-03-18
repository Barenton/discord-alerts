package io.github.barenton.discordalerts.dispatch;

import io.github.barenton.discordalerts.config.DiscordAlertsConfig;
import io.github.barenton.discordalerts.config.WebhookConfig;
import io.github.barenton.discordalerts.format.DiscordPayload;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;

public final class WebhookHttpClient {
    private static final int MAX_ATTEMPTS = 3;
    private static final int TOO_MANY_REQUESTS_STATUS = 429;
    private static final int MIN_RETRYABLE_SERVER_ERROR_STATUS = 500;
    private static final int MAX_RETRYABLE_SERVER_ERROR_STATUS = 599;
    private static final int MAX_RESPONSE_SUMMARY_LENGTH = 280;
    private static final long DEFAULT_RETRY_DELAY_MS = 1_000L;
    private static final String RETRY_AFTER_HEADER = "Retry-After";
    private static final String RATE_LIMIT_RESET_AFTER_HEADER = "X-RateLimit-Reset-After";
    private static final Pattern BODY_RETRY_AFTER_PATTERN = Pattern.compile("\"retry_after\"\\s*:\\s*(\\d+(?:\\.\\d+)?)");

    private final RetrySleeper retrySleeper;

    public WebhookHttpClient() {
        this(Thread::sleep);
    }

    WebhookHttpClient(RetrySleeper retrySleeper) {
        this.retrySleeper = Objects.requireNonNull(retrySleeper, "retrySleeper");
    }

    public WebhookDelivery deliver(HttpClient client, DiscordAlertsConfig config, WebhookConfig webhook, DiscordPayload payload, Logger logger) {
        Objects.requireNonNull(client, "client");
        Objects.requireNonNull(config, "config");
        Objects.requireNonNull(webhook, "webhook");
        Objects.requireNonNull(payload, "payload");
        Objects.requireNonNull(logger, "logger");

        String body = payload.toJson();
        long retryDelayMs = 0L;

        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            if (retryDelayMs > 0L) {
                if (!sleep(retryDelayMs)) {
                    return WebhookDelivery.failure(0, "Interrupted while waiting to retry delivery.");
                }
            }

            try {
                HttpRequest request = HttpRequest.newBuilder(URI.create(webhook.url()))
                    .header("Content-Type", "application/json")
                    .timeout(Duration.ofMillis(config.requestTimeoutMs()))
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                    .build();

                HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                int statusCode = response.statusCode();
                if (statusCode >= 200 && statusCode < 300) {
                    return WebhookDelivery.success(statusCode);
                }

                if (statusCode == TOO_MANY_REQUESTS_STATUS && attempt < MAX_ATTEMPTS) {
                    retryDelayMs = retryDelayMillis(response).orElse(DEFAULT_RETRY_DELAY_MS);
                    logger.debug(
                        "Discord webhook rate limited; retrying in {} ms (attempt {}/{}).",
                        retryDelayMs,
                        attempt + 1,
                        MAX_ATTEMPTS
                    );
                    continue;
                }

                if (isRetryableStatus(statusCode) && attempt < MAX_ATTEMPTS) {
                    retryDelayMs = attempt * DEFAULT_RETRY_DELAY_MS;
                    logger.debug(
                        "Discord webhook returned retryable HTTP {}; retrying in {} ms (attempt {}/{}).",
                        statusCode,
                        retryDelayMs,
                        attempt + 1,
                        MAX_ATTEMPTS
                    );
                    continue;
                }

                return WebhookDelivery.failure(statusCode, "Discord webhook returned HTTP " + statusCode + ": " + abbreviate(response.body()));
            } catch (IOException exception) {
                if (attempt < MAX_ATTEMPTS) {
                    retryDelayMs = attempt * DEFAULT_RETRY_DELAY_MS;
                    logger.debug(
                        "Discord webhook delivery hit IO failure {}; retrying in {} ms (attempt {}/{}).",
                        exception.getMessage(),
                        retryDelayMs,
                        attempt + 1,
                        MAX_ATTEMPTS
                    );
                    continue;
                }
                return WebhookDelivery.failure(0, "Webhook delivery failed: " + exception.getMessage());
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                return WebhookDelivery.failure(0, "Webhook delivery interrupted.");
            } catch (IllegalArgumentException exception) {
                return WebhookDelivery.failure(0, "Invalid webhook URL: " + exception.getMessage());
            }
        }

        return WebhookDelivery.failure(0, "Webhook delivery failed after retries.");
    }

    private Optional<Long> retryDelayMillis(HttpResponse<String> response) {
        Optional<Long> headerDelay = parseDelayHeader(response, RETRY_AFTER_HEADER)
            .or(() -> parseDelayHeader(response, RATE_LIMIT_RESET_AFTER_HEADER));
        if (headerDelay.isPresent()) {
            return headerDelay;
        }

        return parseDelayFromBody(response.body());
    }

    private Optional<Long> parseDelayHeader(HttpResponse<?> response, String headerName) {
        Optional<String> headerValue = response.headers().firstValue(headerName);
        if (headerValue.isEmpty()) {
            return Optional.empty();
        }

        return parseDelaySeconds(headerValue.get());
    }

    private Optional<Long> parseDelayFromBody(String body) {
        if (body == null || body.isBlank()) {
            return Optional.empty();
        }

        Matcher matcher = BODY_RETRY_AFTER_PATTERN.matcher(body);
        if (!matcher.find()) {
            return Optional.empty();
        }

        return parseDelaySeconds(matcher.group(1));
    }

    private Optional<Long> parseDelaySeconds(String rawDelaySeconds) {
        String retryAfter = rawDelaySeconds.trim();
        if (!retryAfter.matches("\\d+(?:\\.\\d+)?")) {
            return Optional.empty();
        }

        double seconds = Double.parseDouble(retryAfter);
        return Optional.of(Math.max(1L, Math.round(seconds * 1_000L)));
    }

    private boolean sleep(long delayMs) {
        try {
            retrySleeper.sleep(delayMs);
            return true;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private boolean isRetryableStatus(int statusCode) {
        return statusCode >= MIN_RETRYABLE_SERVER_ERROR_STATUS && statusCode <= MAX_RETRYABLE_SERVER_ERROR_STATUS;
    }

    private String abbreviate(String value) {
        if (value == null || value.isBlank()) {
            return "no response body";
        }
        if (value.length() <= MAX_RESPONSE_SUMMARY_LENGTH) {
            return value;
        }
        return value.substring(0, MAX_RESPONSE_SUMMARY_LENGTH - 3) + "...";
    }

    @FunctionalInterface
    interface RetrySleeper {
        void sleep(long delayMs) throws InterruptedException;
    }
}
