package io.github.barenton.discordalerts;

import io.github.barenton.discordalerts.config.DiscordAlertsConfigLoader;
import io.github.barenton.discordalerts.dispatch.RouteResolver;
import io.github.barenton.discordalerts.dispatch.WebhookHttpClient;
import io.github.barenton.discordalerts.format.DiscordEmbedFormatter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DiscordAlertsRuntimeTest {
    @TempDir
    Path tempDir;

    @Test
    void invalidReloadKeepsPreviousRuntimeState() throws IOException {
        Path configPath = tempDir.resolve(DiscordAlertsConfigLoader.CONFIG_FILE_NAME);
        Files.writeString(configPath, """
            enabled = true

            [defaults]
            footer = "discord-alerts"
            allowed_mentions = false

            [webhooks.main]
            url = "https://example.com/webhook"

            [routes."alias"]
            webhook = "main"
            color = 3447003
            """);

        DiscordAlertsRuntime runtime = new DiscordAlertsRuntime(
            LoggerFactory.getLogger("discord-alerts-test"),
            new DiscordAlertsConfigLoader(configPath),
            new RouteResolver(),
            new DiscordEmbedFormatter(),
            new WebhookHttpClient()
        );

        assertTrue(runtime.reload().success());
        Files.writeString(configPath, "enabled = true\nqueue_capacity = \"bad\"\n");

        DiscordAlertsReloadResult failedReload = runtime.reload();
        DiscordAlertsStatus status = runtime.status();

        assertFalse(failedReload.success());
        assertTrue(status.enabled());
        assertTrue(status.webhookCount() == 1);
        assertTrue(status.routeCount() == 1);
        assertTrue(status.configError() != null && !status.configError().isBlank());
    }
}
