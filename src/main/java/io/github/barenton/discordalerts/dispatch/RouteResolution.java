package io.github.barenton.discordalerts.dispatch;

import io.github.barenton.discordalerts.config.RouteConfig;
import io.github.barenton.discordalerts.config.WebhookConfig;

public record RouteResolution(
    String matchedNamespace,
    String webhookName,
    RouteConfig route,
    WebhookConfig webhook
) {
    public static final String DEFAULT_MATCH = "<default>";

    public boolean isDefaultRoute() {
        return DEFAULT_MATCH.equals(matchedNamespace);
    }
}
