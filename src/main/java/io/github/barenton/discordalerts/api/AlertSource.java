package io.github.barenton.discordalerts.api;

import java.util.Objects;

/**
 * Reusable, thread-safe namespace prefix. Store this in a static field and
 * submit relative alert names. Each submission looks up the active service.
 */
public final class AlertSource {
    private final String prefix;

    AlertSource(String prefix) {
        this.prefix = checked(prefix);
    }

    /** Submits a copy under this source, ignoring the admission result. */
    public void send(Alert alert) {
        DiscordAlerts.get().send(scoped(alert));
    }

    /** Returns immediate queue admission for a relative alert. */
    public AlertSubmissionResult trySend(Alert alert) {
        return DiscordAlerts.get().trySend(scoped(alert));
    }

    private Alert scoped(Alert alert) {
        return new Alert(prefix + "." + checked(alert.namespace()), alert.title(), alert.message(),
            alert.severity(), alert.actor(), alert.subject(), alert.fields(), alert.footer(),
            alert.timestamp(), alert.colorOverride());
    }

    private static String checked(String name) {
        Objects.requireNonNull(name, "namespace");
        if (name.isEmpty() || name.startsWith(".") || name.endsWith(".") || name.contains("..")
            || name.chars().anyMatch(Character::isWhitespace)) {
            throw new IllegalArgumentException("Use nonempty dot-separated namespace segments without whitespace.");
        }
        return name;
    }
}
