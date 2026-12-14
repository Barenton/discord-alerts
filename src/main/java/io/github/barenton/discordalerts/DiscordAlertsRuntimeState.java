package io.github.barenton.discordalerts;

import io.github.barenton.discordalerts.config.DiscordAlertsConfig;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.function.Supplier;

public record DiscordAlertsRuntimeState(DiscordAlertsConfig config, boolean enabled, Supplier<HttpClient> clientFactory) {
    public DiscordAlertsRuntimeState(DiscordAlertsConfig config) {
        this(config, config.hasDeliveryTargets(), () -> HttpClient.newBuilder()
            .connectTimeout(Duration.ofMillis(config.connectTimeoutMs()))
            .build());
    }
}
