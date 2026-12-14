package io.github.barenton.discordalerts.dispatch;

import java.net.http.HttpResponse;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class RetryPolicy {
    static final int MAX_ATTEMPTS = 3;
    static final long MAX_WAIT_MS = 5_000L;
    private static final long DEFAULT_RETRY_DELAY_MS = 1_000L;
    private static final String RETRY_AFTER_HEADER = "Retry-After";
    private static final String RATE_LIMIT_RESET_AFTER_HEADER = "X-RateLimit-Reset-After";
    private static final Pattern BODY_RETRY_AFTER_PATTERN = Pattern.compile("\"retry_after\"\\s*:\\s*(\\d+(?:\\.\\d+)?)");

    private RetryPolicy() {
    }

    static long delayMillis(int attempt, HttpResponse<String> response) {
        if (response != null && response.statusCode() == 429) {
            return retryDelayMillis(response).orElse(DEFAULT_RETRY_DELAY_MS);
        }
        if (attempt < MAX_ATTEMPTS && (response == null || response.statusCode() / 100 == 5)) {
            return attempt * DEFAULT_RETRY_DELAY_MS;
        }
        return 0;
    }

    private static Optional<Long> retryDelayMillis(HttpResponse<String> response) {
        Optional<Long> headerDelay = parseDelayHeader(response, RETRY_AFTER_HEADER)
            .or(() -> parseDelayHeader(response, RATE_LIMIT_RESET_AFTER_HEADER));
        if (headerDelay.isPresent()) {
            return headerDelay;
        }

        return parseDelayFromBody(response.body());
    }

    private static Optional<Long> parseDelayHeader(HttpResponse<?> response, String headerName) {
        Optional<String> headerValue = response.headers().firstValue(headerName);
        if (headerValue.isEmpty()) {
            return Optional.empty();
        }

        return parseDelaySeconds(headerValue.get());
    }

    private static Optional<Long> parseDelayFromBody(String body) {
        if (body == null || body.isBlank()) {
            return Optional.empty();
        }

        Matcher matcher = BODY_RETRY_AFTER_PATTERN.matcher(body);
        if (!matcher.find()) {
            return Optional.empty();
        }

        return parseDelaySeconds(matcher.group(1));
    }

    private static Optional<Long> parseDelaySeconds(String rawDelaySeconds) {
        String retryAfter = rawDelaySeconds.trim();
        if (!retryAfter.matches("\\d+(?:\\.\\d+)?")) {
            return Optional.empty();
        }

        double seconds = Double.parseDouble(retryAfter);
        return Optional.of(Math.max(1L, Math.round(seconds * 1_000L)));
    }
}
