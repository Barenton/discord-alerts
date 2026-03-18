package io.github.barenton.discordalerts.dispatch;

public record WebhookDelivery(boolean success, int statusCode, String summary) {
    public static WebhookDelivery success(int statusCode) {
        return new WebhookDelivery(true, statusCode, "HTTP " + statusCode);
    }

    public static WebhookDelivery failure(int statusCode, String summary) {
        return new WebhookDelivery(false, statusCode, summary);
    }
}
