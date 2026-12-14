package io.github.barenton.discordalerts.dispatch;

/** Outcome of one HTTP attempt. The dispatcher owns retry scheduling. */
record WebhookDelivery(boolean success, int statusCode, String summary, long delayMs) {
    static WebhookDelivery failure(int statusCode, String summary) {
        return new WebhookDelivery(false, statusCode, summary, 0);
    }

    boolean shouldRetry(int attempt) {
        return attempt < RetryPolicy.MAX_ATTEMPTS && delayMs > 0 && delayMs <= RetryPolicy.MAX_WAIT_MS;
    }
}
