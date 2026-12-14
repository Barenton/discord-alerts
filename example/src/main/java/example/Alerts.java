package example;

import io.github.barenton.discordalerts.api.Alert;
import io.github.barenton.discordalerts.api.AlertSource;
import io.github.barenton.discordalerts.api.DiscordAlerts;

final class Alerts {
    private static final AlertSource SOURCE = DiscordAlerts.source("alerts-example");

    static String serverStarted() {
        return SOURCE.trySend(Alert.builder("server.started").message("Example server ready").build()).name();
    }
}
