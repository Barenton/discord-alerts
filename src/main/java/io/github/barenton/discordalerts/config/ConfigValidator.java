package io.github.barenton.discordalerts.config;

import java.net.URI;
import java.net.http.HttpRequest;
import java.util.List;

final class ConfigValidator {
    private ConfigValidator() {
    }

    static void validate(DiscordAlertsConfig config, List<String> errors) {
        positive("queue_capacity", config.queueCapacity(), errors);
        positive("worker_threads", config.workerThreads(), errors);
        positive("connect_timeout_ms", config.connectTimeoutMs(), errors);
        positive("request_timeout_ms", config.requestTimeoutMs(), errors);
        if (config.shutdownFlushTimeoutMs() < 0) {
            errors.add("`shutdown_flush_timeout_ms` cannot be negative.");
        }
        if (config.enabled() && config.webhooks().isEmpty()) {
            errors.add("At least one webhook must be configured when `enabled = true`.");
        }
        config.webhooks().forEach((name, webhook) -> {
            if (name.isBlank() || !name.equals(name.strip())) {
                errors.add("Webhook names must be nonempty with no surrounding whitespace.");
            }
            try {
                URI uri = URI.create(webhook.url());
                HttpRequest.newBuilder(uri);
                if (uri.getUserInfo() != null || uri.getFragment() != null || uri.getPort() > 65535 || uri.getPort() == 0) {
                    throw new IllegalArgumentException();
                }
            } catch (IllegalArgumentException ignored) {
                errors.add("`webhooks." + name + ".url` must be a valid HTTP or HTTPS URL without credentials or fragments.");
            }
        });
        validateRoute("defaults", config.defaults(), config, errors);
        config.routes().forEach((name, route) -> {
            String path = "routes.\"" + name + "\"";
            if (name.isEmpty() || name.startsWith(".") || name.endsWith(".") || name.contains("..")
                || name.chars().anyMatch(Character::isWhitespace)) {
                errors.add("Invalid namespace in `" + path + "`. Use nonempty dot-separated segments.");
            }
            validateRoute(path, route, config, errors);
        });
    }

    private static void positive(String key, int value, List<String> errors) {
        if (value < 1) {
            errors.add("`" + key + "` must be at least 1.");
        }
    }

    private static void validateRoute(String path, RouteConfig route, DiscordAlertsConfig config, List<String> errors) {
        if (route.webhook() != null && !config.webhooks().containsKey(route.webhook())) {
            errors.add("`" + path + ".webhook` references an unknown webhook.");
        }
        if (route.color() != null && (route.color() < 0 || route.color() > 0xFFFFFF)) {
            errors.add("`" + path + ".color` must be between 0 and 16777215.");
        }
    }
}
