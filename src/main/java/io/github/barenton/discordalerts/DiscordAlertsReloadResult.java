package io.github.barenton.discordalerts;

import java.util.List;

public record DiscordAlertsReloadResult(boolean success, List<String> messages) {
    public DiscordAlertsReloadResult {
        messages = List.copyOf(messages);
    }
}
