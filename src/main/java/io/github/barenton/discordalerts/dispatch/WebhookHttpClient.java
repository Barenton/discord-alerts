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

public final class WebhookHttpClient {
    WebhookDelivery deliver(HttpClient client, DiscordAlertsConfig config, WebhookConfig webhook,
                            DiscordPayload payload, int attempt) {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(webhook.url()))
                .header("Content-Type", "application/json")
                .timeout(Duration.ofMillis(config.requestTimeoutMs()))
                .POST(HttpRequest.BodyPublishers.ofString(payload.toJson(), StandardCharsets.UTF_8))
                .build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            int status = response.statusCode();
            return new WebhookDelivery(status / 100 == 2, status, "Discord webhook returned HTTP " + status,
                RetryPolicy.delayMillis(attempt, response));
        } catch (IllegalArgumentException exception) {
            return WebhookDelivery.failure(0, "Invalid webhook request.");
        } catch (IOException exception) {
            return new WebhookDelivery(false, 0, "Webhook delivery failed (" + exception.getClass().getSimpleName() + ")",
                RetryPolicy.delayMillis(attempt, null));
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return WebhookDelivery.failure(0, "Webhook delivery interrupted.");
        }
    }
}
