package io.github.barenton.discordalerts;

import io.github.barenton.discordalerts.config.ConfigValidationException;
import io.github.barenton.discordalerts.config.DiscordAlertsConfigLoader;
import io.github.barenton.discordalerts.dispatch.RouteResolution;
import io.github.barenton.discordalerts.dispatch.RouteResolver;
import io.github.barenton.discordalerts.dispatch.WebhookHttpClient;
import io.github.barenton.discordalerts.format.DiscordEmbedFormatter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DiscordAlertsRuntimeTest {
    @TempDir
    Path tempDir;

    @ParameterizedTest
    @ValueSource(strings = {
        "[routes.alias.deleted]\ncolor = 1",
        "[routes.'alias..deleted']\ncolor = 1",
        "[defaults]\ncolor = 16777216",
        "[defaults]\nallowed_mention = true",
        "queue_size = 12",
        "[webhooks.main]\nurl = 'https://example.com:99999/private'",
        "[webhooks.main]\nurl = 'https://example.com/private bad'",
        "[webhooks.main]\nurl = 'https://example.com/private'\nuser = 'test'"
    })
    void invalidSettingsAreRejectedWithoutEchoingSecrets(String input) throws IOException {
        Path path = tempDir.resolve("alerts.toml");
        Files.writeString(path, input);
        var loader = new DiscordAlertsConfigLoader(path);
        var failure = assertThrows(ConfigValidationException.class, loader::load);
        assertFalse(failure.errors().toString().contains("private"));
    }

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

    @Test
    void quotedDottedRouteKeysReloadSuccessfully() throws IOException {
        Path configPath = tempDir.resolve(DiscordAlertsConfigLoader.CONFIG_FILE_NAME);
        Files.writeString(configPath, """
            enabled = true

            [defaults]
            footer = "xfer"
            allowed_mentions = false

            [webhooks.main]
            url = "https://example.com/webhook"

            [routes."xfer.transfer.completed"]
            webhook = "main"
            title = "Transfer Completed"
            color = 3066993
            """);

        DiscordAlertsRuntime runtime = new DiscordAlertsRuntime(
            LoggerFactory.getLogger("discord-alerts-test"),
            new DiscordAlertsConfigLoader(configPath),
            new RouteResolver(),
            new DiscordEmbedFormatter(),
            new WebhookHttpClient()
        );

        DiscordAlertsReloadResult reloadResult = runtime.reload();
        RouteResolution resolution = runtime.previewRoute("xfer.transfer.completed");

        assertTrue(reloadResult.success());
        assertEquals(1, runtime.status().routeCount());
        assertEquals("main", resolution.webhookName());
        assertEquals("xfer.transfer.completed", resolution.matchedNamespace());
    }
}
