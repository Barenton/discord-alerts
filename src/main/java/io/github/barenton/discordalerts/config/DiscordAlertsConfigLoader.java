package io.github.barenton.discordalerts.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.loader.api.FabricLoader;
import org.tomlj.Toml;
import org.tomlj.TomlParseResult;
import org.tomlj.TomlTable;

public final class DiscordAlertsConfigLoader {
    public static final String CONFIG_FILE_NAME = "discord-alerts.toml";

    private static final String DEFAULT_CONFIG = """
        # Discord Alerts configuration
        # Set enabled = true after adding at least one webhook and any routes you want to deliver.
        enabled = false
        server_name = ""
        queue_capacity = 1000
        connect_timeout_ms = 5000
        request_timeout_ms = 10000
        shutdown_flush_timeout_ms = 3000

        [defaults]
        footer = "discord-alerts"
        allowed_mentions = false

        # Example:
        # [webhooks.main]
        # url = "https://discord.com/api/webhooks/..."
        #
        # [routes."alias"]
        # webhook = "main"
        # color = 3447003
        """;

    private final Path configPath;

    public DiscordAlertsConfigLoader() {
        this(FabricLoader.getInstance().getConfigDir().resolve(CONFIG_FILE_NAME));
    }

    public DiscordAlertsConfigLoader(Path configPath) {
        this.configPath = configPath;
    }

    public Path configPath() {
        return configPath;
    }

    public DiscordAlertsConfig load() throws IOException, ConfigValidationException {
        writeDefaultConfigIfMissing();
        return readExisting();
    }

    public DiscordAlertsConfig readExisting() throws IOException, ConfigValidationException {

        TomlParseResult result = Toml.parse(configPath);
        List<String> errors = new ArrayList<>();
        result.errors().forEach(error -> errors.add("Invalid TOML at " + error.position()));
        if (!errors.isEmpty()) {
            throw new ConfigValidationException(errors);
        }

        DiscordAlertsConfig config = parse(result, errors);
        if (!errors.isEmpty()) {
            throw new ConfigValidationException(errors);
        }

        return config;
    }

    private void writeDefaultConfigIfMissing() throws IOException {
        Path parent = configPath.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        if (!Files.exists(configPath)) {
            Files.writeString(configPath, DEFAULT_CONFIG, StandardCharsets.UTF_8);
        }
    }

    private DiscordAlertsConfig parse(TomlTable root, List<String> errors) {
        checkKeys(root, "", errors, "enabled", "server_name", "queue_capacity", "worker_threads", "connect_timeout_ms",
            "request_timeout_ms", "shutdown_flush_timeout_ms", "defaults", "webhooks", "routes");
        boolean enabled = readBoolean(root, "enabled", false, errors);
        String serverName = readString(root, "server_name", "", errors);
        int queueCapacity = readInt(root, "queue_capacity", DiscordAlertsConfig.DEFAULT_QUEUE_CAPACITY, errors);
        int workerThreads = readInt(root, "worker_threads", DiscordAlertsConfig.DEFAULT_WORKER_THREADS, errors);
        int connectTimeoutMs = readInt(root, "connect_timeout_ms", DiscordAlertsConfig.DEFAULT_CONNECT_TIMEOUT_MS, errors);
        int requestTimeoutMs = readInt(root, "request_timeout_ms", DiscordAlertsConfig.DEFAULT_REQUEST_TIMEOUT_MS, errors);
        int shutdownFlushTimeoutMs = readInt(root, "shutdown_flush_timeout_ms", DiscordAlertsConfig.DEFAULT_SHUTDOWN_FLUSH_TIMEOUT_MS, errors);

        RouteConfig defaults = readRouteConfig(readTable(root, "defaults", errors), "defaults", errors);
        Map<String, WebhookConfig> webhooks = readWebhookConfigs(readTable(root, "webhooks", errors), errors);
        Map<String, RouteConfig> routes = readRouteConfigs(readTable(root, "routes", errors), errors);

        DiscordAlertsConfig config = new DiscordAlertsConfig(
            enabled,
            serverName,
            queueCapacity,
            workerThreads,
            connectTimeoutMs,
            requestTimeoutMs,
            shutdownFlushTimeoutMs,
            defaults,
            webhooks,
            routes
        );
        ConfigValidator.validate(config, errors);
        return config;
    }

    private Map<String, WebhookConfig> readWebhookConfigs(TomlTable table, List<String> errors) {
        if (table == null) {
            return Map.of();
        }

        Map<String, WebhookConfig> webhooks = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : table.entrySet()) {
            String key = entry.getKey();
            Object raw = entry.getValue();
            if (!(raw instanceof TomlTable webhookTable)) {
                errors.add("`webhooks." + key + "` must be a table.");
                continue;
            }

            checkKeys(webhookTable, "webhooks." + key + ".", errors, "url", "username", "avatar_url");
            String url = readString(webhookTable, "url", null, errors, "webhooks." + key + ".url");
            if (url == null || url.isBlank()) {
                errors.add("`webhooks." + key + ".url` is required.");
                continue;
            }

            webhooks.put(
                key,
                new WebhookConfig(
                    url,
                    readString(webhookTable, "username", null, errors, "webhooks." + key + ".username"),
                    readString(webhookTable, "avatar_url", null, errors, "webhooks." + key + ".avatar_url")
                )
            );
        }

        return webhooks;
    }

    private Map<String, RouteConfig> readRouteConfigs(TomlTable table, List<String> errors) {
        if (table == null) {
            return Map.of();
        }

        Map<String, RouteConfig> routes = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : table.entrySet()) {
            String key = entry.getKey();
            Object raw = entry.getValue();
            if (!(raw instanceof TomlTable routeTable)) {
                errors.add("`routes." + key + "` must be a table.");
                continue;
            }
            routes.put(key, readRouteConfig(routeTable, "routes.\"" + key + "\"", errors));
        }
        return routes;
    }

    private RouteConfig readRouteConfig(TomlTable table, String path, List<String> errors) {
        if (table == null) {
            return RouteConfig.empty();
        }

        checkKeys(table, path + ".", errors, "webhook", "username", "avatar_url", "color", "footer",
            "allowed_mentions", "mention", "title");
        return new RouteConfig(
            readString(table, "webhook", null, errors, path + ".webhook"),
            readString(table, "username", null, errors, path + ".username"),
            readString(table, "avatar_url", null, errors, path + ".avatar_url"),
            readOptionalInt(table, "color", errors, path + ".color"),
            readString(table, "footer", null, errors, path + ".footer"),
            readOptionalBoolean(table, "allowed_mentions", errors, path + ".allowed_mentions"),
            readString(table, "mention", null, errors, path + ".mention"),
            readString(table, "title", null, errors, path + ".title")
        );
    }

    private void checkKeys(TomlTable table, String prefix, List<String> errors, String... allowed) {
        List<String> keys = List.of(allowed);
        for (String key : table.keySet()) {
            if (!keys.contains(key)) {
                String hint = prefix.startsWith("routes.") ? " Quote dotted routes like [routes.\"alias.deleted\"]." : "";
                errors.add("Unknown setting `" + prefix + key + "`." + hint);
            }
        }
    }

    private TomlTable readTable(TomlTable table, String key, List<String> errors) {
        Object value = table.get(key);
        if (value == null) {
            return null;
        }
        if (value instanceof TomlTable tomlTable) {
            return tomlTable;
        }
        errors.add("`" + key + "` must be a table.");
        return null;
    }

    private boolean readBoolean(TomlTable table, String key, boolean defaultValue, List<String> errors) {
        Boolean value = readOptionalBoolean(table, key, errors, key);
        return value == null ? defaultValue : value;
    }

    private Boolean readOptionalBoolean(TomlTable table, String key, List<String> errors, String path) {
        Object value = table.get(key);
        if (value == null) {
            return null;
        }
        if (value instanceof Boolean bool) {
            return bool;
        }
        errors.add("`" + path + "` must be a boolean.");
        return null;
    }

    private int readInt(TomlTable table, String key, int defaultValue, List<String> errors) {
        Integer value = readOptionalInt(table, key, errors, key);
        return value == null ? defaultValue : value;
    }

    private Integer readOptionalInt(TomlTable table, String key, List<String> errors, String path) {
        Object value = table.get(key);
        if (value == null) {
            return null;
        }
        if (value instanceof Long longValue) {
            try {
                return Math.toIntExact(longValue);
            } catch (ArithmeticException exception) {
                errors.add("`" + path + "` is outside the supported integer range.");
                return null;
            }
        }
        errors.add("`" + path + "` must be an integer.");
        return null;
    }

    private String readString(TomlTable table, String key, String defaultValue, List<String> errors) {
        return readString(table, key, defaultValue, errors, key);
    }

    private String readString(TomlTable table, String key, String defaultValue, List<String> errors, String path) {
        Object value = table.get(key);
        if (value == null) {
            return defaultValue;
        }
        if (value instanceof String stringValue) {
            return stringValue;
        }
        errors.add("`" + path + "` must be a string.");
        return defaultValue;
    }
}
