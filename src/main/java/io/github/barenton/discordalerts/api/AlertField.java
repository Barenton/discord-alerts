package io.github.barenton.discordalerts.api;

import java.util.Objects;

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
