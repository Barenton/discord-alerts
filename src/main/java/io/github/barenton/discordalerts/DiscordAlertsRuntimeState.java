package io.github.barenton.discordalerts;

import io.github.barenton.discordalerts.config.DiscordAlertsConfig;
import java.net.http.HttpClient;
import java.util.Objects;

public record DiscordAlertsRuntimeState(DiscordAlertsConfig config, HttpClient httpClient) {
    public DiscordAlertsRuntimeState {
        config = Objects.requireNonNull(config, "config");
        httpClient = Objects.requireNonNull(httpClient, "httpClient");
    }
}
