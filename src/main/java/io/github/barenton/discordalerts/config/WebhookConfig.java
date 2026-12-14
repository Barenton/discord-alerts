package io.github.barenton.discordalerts.config;

import java.util.Objects;

public record WebhookConfig(String url, String username, String avatarUrl) {
    public WebhookConfig {
        url = Objects.requireNonNull(url, "url").trim();
        if (url.isEmpty()) {
            throw new IllegalArgumentException("Webhook URL cannot be blank.");
        }
    }

    @Override
    public String toString() {
        return "WebhookConfig[redacted]";
    }
}
