package io.github.barenton.discordalerts.config;

import java.util.Map;

public record DiscordAlertsConfig(
    boolean enabled,
    String serverName,
    int queueCapacity,
    int workerThreads,
    int connectTimeoutMs,
    int requestTimeoutMs,
    int shutdownFlushTimeoutMs,
    RouteConfig defaults,
    Map<String, WebhookConfig> webhooks,
    Map<String, RouteConfig> routes
) {
    public static final int DEFAULT_QUEUE_CAPACITY = 1000;
    public static final int DEFAULT_WORKER_THREADS = 1;
    public static final int DEFAULT_CONNECT_TIMEOUT_MS = 5_000;
    public static final int DEFAULT_REQUEST_TIMEOUT_MS = 10_000;
    public static final int DEFAULT_SHUTDOWN_FLUSH_TIMEOUT_MS = 3_000;
    public static final String DEFAULT_FOOTER = "discord-alerts";

    public DiscordAlertsConfig {
        serverName = serverName == null ? "" : serverName;
        defaults = defaults == null ? new RouteConfig(null, null, null, null, DEFAULT_FOOTER, false, null, null) : defaults;
        webhooks = webhooks == null ? Map.of() : Map.copyOf(webhooks);
        routes = routes == null ? Map.of() : Map.copyOf(routes);
    }

    public static DiscordAlertsConfig disabled() {
        return new DiscordAlertsConfig(
            false,
            "",
            DEFAULT_QUEUE_CAPACITY,
            DEFAULT_WORKER_THREADS,
            DEFAULT_CONNECT_TIMEOUT_MS,
            DEFAULT_REQUEST_TIMEOUT_MS,
            DEFAULT_SHUTDOWN_FLUSH_TIMEOUT_MS,
            new RouteConfig(null, null, null, null, DEFAULT_FOOTER, false, null, null),
            Map.of(),
            Map.of()
        );
    }

    public boolean hasDeliveryTargets() {
        if (!enabled) {
            return false;
        }

        if (referencesKnownWebhook(defaults.webhook())) {
            return true;
        }

        return routes.values().stream().anyMatch(route -> referencesKnownWebhook(route.webhook()));
    }

    private boolean referencesKnownWebhook(String webhookName) {
        return webhookName != null && !webhookName.isBlank() && webhooks.containsKey(webhookName);
    }
}
