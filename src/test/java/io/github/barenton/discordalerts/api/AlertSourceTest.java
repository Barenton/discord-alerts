package io.github.barenton.discordalerts.api;

import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AlertSourceTest {
    @Test
    void cachedSourceUsesCurrentServiceAndPreservesRelativeAlert() {
        var source = DiscordAlerts.source("economy");
        var alert = Alert.builder("tax.updated").field("Rate", "5%").build();
        var received = new AtomicReference<Alert>();
        assertEquals(AlertSubmissionResult.DISABLED, source.trySend(alert));
        var previous = DiscordAlerts.get();
        try {
            DiscordAlerts.install(new DiscordAlertsService() {
                public void send(Alert submitted) {
                    received.set(submitted);
                }

                public boolean isEnabled() {
                    return true;
                }
            });
            assertEquals(AlertSubmissionResult.UNCONFIRMED, source.trySend(alert));
            assertEquals("economy.tax.updated", received.get().namespace());
            assertEquals(alert.timestamp(), received.get().timestamp());
            assertEquals(alert.fields(), received.get().fields());
            assertEquals("tax.updated", alert.namespace());
        } finally {
            DiscordAlerts.install(previous);
        }
    }

    @Test
    void rejectsEmptyNamespaceSegments() {
        assertThrows(IllegalArgumentException.class, () -> DiscordAlerts.source("economy."));
        assertThrows(IllegalArgumentException.class, () -> DiscordAlerts.source("economy")
            .send(Alert.builder("tax..updated").build()));
    }
}
