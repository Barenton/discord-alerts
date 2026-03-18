package io.github.barenton.discordalerts.command;

import com.mojang.brigadier.arguments.StringArgumentType;
import io.github.barenton.discordalerts.DiscordAlertsReloadResult;
import io.github.barenton.discordalerts.DiscordAlertsRuntime;
import io.github.barenton.discordalerts.DiscordAlertsStatus;
import io.github.barenton.discordalerts.api.Alert;
import io.github.barenton.discordalerts.api.AlertSeverity;
import io.github.barenton.discordalerts.dispatch.RouteResolution;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.text.Text;

public final class DiscordAlertsCommand {
    private static final String ROOT_COMMAND = "discordalerts";
    private static final String TEST_ALERT_TITLE = "Discord Alerts Test";
    private static final String TEST_ALERT_MESSAGE = "Synthetic test alert sent from /discordalerts test.";

    private DiscordAlertsCommand() {
    }

    public static void register(DiscordAlertsRuntime runtime) {
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> dispatcher.register(
            CommandManager.literal(ROOT_COMMAND)
                .requires(CommandManager.requirePermissionLevel(CommandManager.ADMINS_CHECK))
                .then(CommandManager.literal("reload")
                    .executes(context -> executeReload(context.getSource(), runtime)))
                .then(CommandManager.literal("status")
                    .executes(context -> executeStatus(context.getSource(), runtime)))
                .then(CommandManager.literal("test")
                    .then(CommandManager.argument("namespace", StringArgumentType.string())
                        .executes(context -> executeTest(
                            context.getSource(),
                            runtime,
                            StringArgumentType.getString(context, "namespace")
                        ))))
        ));
    }

    private static int executeReload(ServerCommandSource source, DiscordAlertsRuntime runtime) {
        DiscordAlertsReloadResult result = runtime.reload();
        if (result.success()) {
            sendLine(source, "Discord Alerts config reloaded.");
            result.messages().forEach(message -> sendLine(source, message));
            return 1;
        }

        sendLine(source, "Discord Alerts reload failed.");
        result.messages().forEach(message -> sendLine(source, message));
        return 0;
    }

    private static int executeStatus(ServerCommandSource source, DiscordAlertsRuntime runtime) {
        DiscordAlertsStatus status = runtime.status();
        sendLine(source, "Health: " + status.runtimeHealth());
        sendLine(source, "Config: " + status.configPath());
        sendLine(source, "Config healthy: " + status.configHealthy());
        sendLine(source, "Enabled: " + status.enabled());
        sendLine(source, "Accepting new alerts: " + status.acceptingAlerts());
        sendLine(source, "Webhooks: " + status.webhookCount());
        sendLine(source, "Routes: " + status.routeCount());
        sendLine(source, "Queue: " + status.queueDepth() + "/" + status.queueCapacity());
        sendLine(source, "Dropped alerts: " + status.droppedAlerts());
        sendLine(source, "Last delivery error: " + status.lastDeliveryError());
        if (status.configError() != null && !status.configError().isBlank()) {
            sendLine(source, "Config error: " + status.configError());
        }
        return 1;
    }

    private static int executeTest(ServerCommandSource source, DiscordAlertsRuntime runtime, String namespace) {
        RouteResolution resolution = runtime.previewRoute(namespace);
        if (resolution.webhook() == null || resolution.webhookName() == null) {
            sendLine(source, "No webhook is configured for namespace `" + namespace + "`.");
            return 0;
        }

        runtime.send(
            Alert.builder(namespace)
                .title(TEST_ALERT_TITLE)
                .message(TEST_ALERT_MESSAGE)
                .severity(AlertSeverity.INFO)
                .actor(source.getName())
                .subject(namespace)
                .field("Matched Route", resolution.matchedNamespace())
                .field("Webhook", resolution.webhookName())
                .build()
        );

        sendLine(
            source,
            "Queued test alert for `" + namespace + "` via " +
                (resolution.isDefaultRoute() ? "the default route" : "route `" + resolution.matchedNamespace() + "`") +
                " -> webhook `" + resolution.webhookName() + "`."
        );
        return 1;
    }

    private static void sendLine(ServerCommandSource source, String message) {
        source.sendFeedback(() -> Text.literal(message), false);
    }
}
