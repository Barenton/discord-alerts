package io.github.barenton.discordalerts.api;

import java.util.Objects;

/** A nonblank name and value displayed in an embed. */
public record AlertField(String name, String value) {
    public AlertField {
        name = Objects.requireNonNull(name, "name").trim();
        value = Objects.requireNonNull(value, "value").trim();
        if (name.isEmpty()) {
            throw new IllegalArgumentException("Alert field name cannot be blank.");
        }
        if (value.isEmpty()) {
            throw new IllegalArgumentException("Alert field value cannot be blank.");
        }
    }
}
