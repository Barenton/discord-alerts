package io.github.barenton.discordalerts.api;

public interface DiscordAlertsService {
    void send(Alert alert);

    boolean isEnabled();
}
