package io.github.barenton.discordalerts.dispatch;

import io.github.barenton.discordalerts.config.DiscordAlertsConfig;
import io.github.barenton.discordalerts.config.RouteConfig;
import io.github.barenton.discordalerts.config.WebhookConfig;
import java.util.Map;
import java.util.Objects;

public final class RouteResolver {
    public RouteResolution resolve(DiscordAlertsConfig config, String namespace) {
        Objects.requireNonNull(config, "config");
        String normalizedNamespace = Objects.requireNonNull(namespace, "namespace").trim();
        if (normalizedNamespace.isEmpty()) {
            throw new IllegalArgumentException("Namespace cannot be blank.");
        }

        Map<String, RouteConfig> routes = config.routes();
        RouteConfig effectiveRoute = config.defaults();
        String matchedNamespace = RouteResolution.DEFAULT_MATCH;

        // Merge matching prefixes from general to specific so child routes inherit parent overrides.
        String[] parts = normalizedNamespace.split("\\.");
        StringBuilder candidate = new StringBuilder();
        for (int index = 0; index < parts.length; index++) {
            if (index > 0) {
                candidate.append('.');
            }
            candidate.append(parts[index]);
            RouteConfig matched = routes.get(candidate.toString());
            if (matched != null) {
                effectiveRoute = matched.merge(effectiveRoute);
                matchedNamespace = candidate.toString();
            }
        }

        return buildResolution(config, matchedNamespace, effectiveRoute);
    }

    private RouteResolution buildResolution(DiscordAlertsConfig config, String matchedNamespace, RouteConfig override) {
        String webhookName = normalizeWebhookName(override.webhook());
        WebhookConfig webhook = webhookName == null ? null : config.webhooks().get(webhookName);
        return new RouteResolution(matchedNamespace, webhookName, override, webhook);
    }

    private String normalizeWebhookName(String webhookName) {
        if (webhookName == null || webhookName.isBlank()) {
            return null;
        }
        return webhookName;
    }
}
