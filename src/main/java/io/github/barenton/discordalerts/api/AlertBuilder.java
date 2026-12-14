package io.github.barenton.discordalerts.api;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Mutable builder for a single producer. Each build snapshots the fields. */
public final class AlertBuilder {
    private final String namespace;
    private final List<AlertField> fields = new ArrayList<>();

    private String title;
    private String message;
    private AlertSeverity severity = AlertSeverity.INFO;
    private String actor;
    private String subject;
    private String footer;
    private Instant timestamp;
    private Integer colorOverride;

    AlertBuilder(String namespace) {
        this.namespace = Objects.requireNonNull(namespace, "namespace");
    }

    public AlertBuilder title(String title) {
        this.title = title;
        return this;
    }

    public AlertBuilder message(String message) {
        this.message = message;
        return this;
    }

    public AlertBuilder severity(AlertSeverity severity) {
        this.severity = severity;
        return this;
    }

    public AlertBuilder actor(String actor) {
        this.actor = actor;
        return this;
    }

    public AlertBuilder subject(String subject) {
        this.subject = subject;
        return this;
    }

    public AlertBuilder footer(String footer) {
        this.footer = footer;
        return this;
    }

    public AlertBuilder timestamp(Instant timestamp) {
        this.timestamp = timestamp;
        return this;
    }

    public AlertBuilder colorOverride(Integer colorOverride) {
        this.colorOverride = colorOverride;
        return this;
    }

    public AlertBuilder field(String name, String value) {
        fields.add(new AlertField(name, value));
        return this;
    }

    public AlertBuilder fields(List<AlertField> fields) {
        Objects.requireNonNull(fields, "fields");
        fields.forEach(field -> this.fields.add(Objects.requireNonNull(field, "field")));
        return this;
    }

    public Alert build() {
        return new Alert(
            namespace,
            title,
            message,
            severity,
            actor,
            subject,
            fields,
            footer,
            timestamp,
            colorOverride
        );
    }
}
