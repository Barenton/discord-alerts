package io.github.barenton.discordalerts.api;

import java.util.Objects;

/** Entry point for server mods. The installed mod provides this class. */
public final class DiscordAlerts {
    private static final DiscordAlertsService NO_OP = new NoOpDiscordAlertsService();

    private static volatile DiscordAlertsService service = NO_OP;

    private DiscordAlerts() {
    }

    /** Creates a reusable source. Use a mod ID or a dotted prefix without empty segments or whitespace. */
    public static AlertSource source(String prefix) {
        return new AlertSource(prefix);
    }

    /** Returns the current service or a no-op before installation. */
    public static DiscordAlertsService get() {
        return service;
    }

    /** Runtime installation hook. Consumer mods should leave the installed service unchanged. */
    public static void install(DiscordAlertsService newService) {
        service = Objects.requireNonNullElse(newService, NO_OP);
    }

    private record NoOpDiscordAlertsService() implements DiscordAlertsService {
        @Override
        public void send(Alert alert) {
        }

        @Override
        public AlertSubmissionResult trySend(Alert alert) {
            return AlertSubmissionResult.DISABLED;
        }

        @Override
        public boolean isEnabled() {
            return false;
        }
    }
}
