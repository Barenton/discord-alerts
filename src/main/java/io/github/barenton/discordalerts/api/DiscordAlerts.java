package io.github.barenton.discordalerts.api;

import java.util.Objects;

public final class DiscordAlerts {
    private static final DiscordAlertsService NO_OP = new NoOpDiscordAlertsService();

    private static volatile DiscordAlertsService service = NO_OP;

    private DiscordAlerts() {
    }

    // Public static facade used by other mods to access the installed runtime service.
    public static DiscordAlertsService get() {
        return service;
    }

    public static void install(DiscordAlertsService newService) {
        service = Objects.requireNonNullElse(newService, NO_OP);
    }

    private record NoOpDiscordAlertsService() implements DiscordAlertsService {
        @Override
        public void send(Alert alert) {
        }

        @Override
        public boolean isEnabled() {
            return false;
        }
    }
}
