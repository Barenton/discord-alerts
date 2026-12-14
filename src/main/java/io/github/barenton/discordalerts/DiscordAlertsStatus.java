package io.github.barenton.discordalerts;

import java.nio.file.Path;
import java.time.Instant;

public record DiscordAlertsStatus(
    boolean enabled,
    boolean acceptingAlerts,
    int webhookCount,
    int routeCount,
    int queueDepth,
    int queueCapacity,
    long droppedAlerts,
    Metrics metrics,
    String lastDeliveryError,
    String configError,
    Path configPath
) {
    public record Metrics(long delivered, long failed, long retries, Instant lastSuccess) {}

    public boolean healthy() {
        return configHealthy() && enabled && acceptingAlerts && "none".equals(lastDeliveryError);
    }

    public boolean configHealthy() {
        return configError == null || configError.isBlank();
    }

    public String runtimeHealth() {
        if (!configHealthy()) {
            return "config-error";
        }
        if (!enabled) {
            return "disabled";
        }
        if (!acceptingAlerts) {
            return "draining";
        }
        if (!"none".equals(lastDeliveryError)) {
            return "degraded";
        }
        return "healthy";
    }
}
