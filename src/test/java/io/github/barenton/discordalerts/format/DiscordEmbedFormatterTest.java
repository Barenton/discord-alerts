package io.github.barenton.discordalerts.format;

import io.github.barenton.discordalerts.api.Alert;
import io.github.barenton.discordalerts.api.AlertSeverity;
import io.github.barenton.discordalerts.config.DiscordAlertsConfig;
import io.github.barenton.discordalerts.config.RouteConfig;
import io.github.barenton.discordalerts.config.WebhookConfig;
import io.github.barenton.discordalerts.dispatch.RouteResolution;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DiscordEmbedFormatterTest {
    private final DiscordEmbedFormatter formatter = new DiscordEmbedFormatter();

    @Test
    void truncatedTitleDoesNotSplitEmoji() {
        var config = DiscordAlertsConfig.disabled();
        var route = new RouteResolution(RouteResolution.DEFAULT_MATCH, null, config.defaults(), null);
        String prefix = "a".repeat(252);
        var alert = Alert.builder("alias.created").title(prefix + "😀test").build();
        assertEquals(prefix + "...", formatter.format(alert, route, config).embeds().getFirst().title());
    }

    @Test
    void formatterUsesRouteDefaultsAndSanitizesMentions() {
        DiscordAlertsConfig config = new DiscordAlertsConfig(
            true,
            "test-server",
            1000,
            1,
            5000,
            10000,
            3000,
            new RouteConfig("main", "Alerts", null, 3447003, "discord-alerts", false, "<@&123>", "Route Title"),
            Map.of("main", new WebhookConfig("https://example.com/webhook", "Webhook Name", null)),
            Map.of()
        );
        RouteResolution resolution = new RouteResolution(
            RouteResolution.DEFAULT_MATCH,
            "main",
            config.defaults(),
            config.webhooks().get("main")
        );
        Alert alert = Alert.builder("alias.created")
            .message("Created by @admin")
            .severity(AlertSeverity.INFO)
            .actor("@console")
            .subject("old-name")
            .build();

        DiscordPayload payload = formatter.format(alert, resolution, config);
        String json = payload.toJson();

        assertEquals("<@&123>", payload.content());
        assertEquals("Alerts", payload.username());
        assertTrue(json.contains("test-server | discord-alerts"));
        assertTrue(json.contains("@\u200Badmin"));
        assertTrue(json.contains("@\u200Bconsole"));
    }

    @Test
    void formatterCapsFieldsAtDiscordLimit() {
        DiscordAlertsConfig config = new DiscordAlertsConfig(
            true,
            "",
            1000,
            1,
            5000,
            10000,
            3000,
            new RouteConfig("main", null, null, 3447003, "discord-alerts", false, null, null),
            Map.of("main", new WebhookConfig("https://example.com/webhook", null, null)),
            Map.of()
        );
        RouteResolution resolution = new RouteResolution(
            RouteResolution.DEFAULT_MATCH,
            "main",
            config.defaults(),
            config.webhooks().get("main")
        );

        var builder = Alert.builder("alias.created")
            .message("Synthetic message");

        for (int index = 0; index < 30; index++) {
            builder.field("Field " + index, "Value " + index);
        }

        DiscordPayload payload = formatter.format(builder.build(), resolution, config);

        assertEquals(25, payload.embeds().get(0).fields().size());
    }

    @Test
    void formatterTruncatesOversizedPayloadPartsToDiscordLimits() {
        DiscordAlertsConfig config = new DiscordAlertsConfig(
            true,
            "server-name",
            1000,
            1,
            5000,
            10000,
            3000,
            new RouteConfig("main", "x".repeat(120), null, 3447003, "f".repeat(3000), false, null, null),
            Map.of("main", new WebhookConfig("https://example.com/webhook", null, null)),
            Map.of()
        );
        RouteResolution resolution = new RouteResolution(
            RouteResolution.DEFAULT_MATCH,
            "main",
            config.defaults(),
            config.webhooks().get("main")
        );

        DiscordPayload payload = formatter.format(
            Alert.builder("alias.created")
                .title("t".repeat(400))
                .message("d".repeat(5000))
                .actor("a".repeat(1200))
                .field("n".repeat(400), "v".repeat(2000))
                .build(),
            resolution,
            config
        );

        DiscordPayload.DiscordEmbed embed = payload.embeds().get(0);
        int totalEmbedCharacters = length(embed.title()) + length(embed.description()) + length(embed.footer());
        for (DiscordPayload.DiscordField field : embed.fields()) {
            totalEmbedCharacters += length(field.name()) + length(field.value());
            assertTrue(field.name().length() <= 256);
            assertTrue(field.value().length() <= 1024);
        }

        assertTrue(payload.username().length() <= 80);
        assertTrue(embed.title().length() <= 256);
        assertTrue(embed.description().length() <= 4096);
        assertTrue(embed.footer().length() <= 2048);
        assertTrue(totalEmbedCharacters <= 6000);
    }

    private int length(String value) {
        return value == null ? 0 : value.length();
    }
}
