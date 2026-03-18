package io.github.barenton.discordalerts.dispatch;

import io.github.barenton.discordalerts.config.DiscordAlertsConfig;
import io.github.barenton.discordalerts.config.RouteConfig;
import io.github.barenton.discordalerts.config.WebhookConfig;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class RouteResolverTest {
    private final RouteResolver routeResolver = new RouteResolver();

    @Test
    void resolvesLongestPrefixMatchBeforeFallback() {
        DiscordAlertsConfig config = new DiscordAlertsConfig(
            true,
            "",
            1000,
            1,
            5000,
            10000,
            3000,
            new RouteConfig("main", null, null, 111, "footer", false, null, null),
            Map.of(
                "main", new WebhookConfig("https://example.com/main", null, null),
                "audit", new WebhookConfig("https://example.com/audit", null, null)
            ),
            Map.of(
                "alias", new RouteConfig("audit", null, null, 222, null, null, null, null),
                "alias.created", new RouteConfig(null, null, null, 333, null, null, null, "Alias Created")
            )
        );

        RouteResolution resolution = routeResolver.resolve(config, "alias.created.deep");

        assertEquals("alias.created", resolution.matchedNamespace());
        assertEquals("audit", resolution.webhookName());
        assertEquals(Integer.valueOf(333), resolution.route().color());
    }

    @Test
    void fallsBackToDefaultRouteWhenNamespaceIsUnknown() {
        DiscordAlertsConfig config = new DiscordAlertsConfig(
            true,
            "",
            1000,
            1,
            5000,
            10000,
            3000,
            new RouteConfig("main", null, null, 111, "footer", false, null, "Default Title"),
            Map.of("main", new WebhookConfig("https://example.com/main", null, null)),
            Map.of()
        );

        RouteResolution resolution = routeResolver.resolve(config, "unknown.namespace");

        assertEquals(RouteResolution.DEFAULT_MATCH, resolution.matchedNamespace());
        assertEquals("main", resolution.webhookName());
        assertEquals("Default Title", resolution.route().title());
    }

    @Test
    void unmatchedNamespacesDoNotResolveAWebhookWhenDefaultsOnlyProvidePresentation() {
        DiscordAlertsConfig config = new DiscordAlertsConfig(
            true,
            "",
            1000,
            1,
            5000,
            10000,
            3000,
            new RouteConfig(null, null, null, 111, "footer", false, null, "Default Title"),
            Map.of("main", new WebhookConfig("https://example.com/main", null, null)),
            Map.of("xfer.transfer.completed", new RouteConfig("main", null, null, 222, null, null, null, null))
        );

        RouteResolution resolution = routeResolver.resolve(config, "xfer.transfer.started");

        assertEquals(RouteResolution.DEFAULT_MATCH, resolution.matchedNamespace());
        assertNull(resolution.webhookName());
        assertEquals("Default Title", resolution.route().title());
    }
}
