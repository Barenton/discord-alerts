package io.github.barenton.discordalerts.api;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/** Immutable alert. The builder defaults to INFO severity and the current timestamp. */
public record Alert(
    String namespace,
    String title,
    String message,
    AlertSeverity severity,
    String actor,
    String subject,
    List<AlertField> fields,
    String footer,
    Instant timestamp,
    Integer colorOverride
) {
    public Alert {
        namespace = Objects.requireNonNull(namespace, "namespace").trim();
        if (namespace.isEmpty()) {
            throw new IllegalArgumentException("Alert namespace cannot be blank.");
        }
        if (colorOverride != null && (colorOverride < 0 || colorOverride > 0xFFFFFF)) {
            throw new IllegalArgumentException("Alert color must be between 0 and 16777215.");
        }
        severity = severity == null ? AlertSeverity.INFO : severity;
        fields = fields == null ? List.of() : List.copyOf(fields);
        fields.forEach(field -> Objects.requireNonNull(field, "Alert fields cannot contain null entries."));
        timestamp = timestamp == null ? Instant.now() : timestamp;
    }

    public static AlertBuilder builder(String namespace) {
        return new AlertBuilder(namespace);
    }
}
