package io.github.barenton.discordalerts.command;

import io.github.barenton.discordalerts.DiscordAlertsReloadResult;
import io.github.barenton.discordalerts.DiscordAlertsRuntime;
import io.github.barenton.discordalerts.DiscordAlertsStatus;
import io.github.barenton.discordalerts.api.Alert;
import io.github.barenton.discordalerts.api.AlertSeverity;
import io.github.barenton.discordalerts.api.AlertSubmissionResult;
import java.time.Duration;
import java.time.Instant;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandPermissionLevels;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.network.chat.Component;

public final class DiscordAlertsCommand {
    private static final String ROOT_COMMAND = "discordalerts";
    private static final String TEST_ALERT_TITLE = "Discord Alerts Test";
    private static final String TEST_ALERT_MESSAGE = "Synthetic test alert sent from /discordalerts test.";

    private DiscordAlertsCommand() {
    }

    public static void register(DiscordAlertsRuntime runtime) {
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> dispatcher.register(
            Commands.literal(ROOT_COMMAND)
                .requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_ADMINS))
                .then(Commands.literal("validate")
                    .executes(context -> {
                        var result = runtime.validate();
                        result.messages().forEach(message -> sendLine(context.getSource(), message));
                        return result.success() ? 1 : 0;
                    }))
                .then(Commands.literal("route")
                    .then(Commands.argument("namespace", StringArgument.string())
                        .executes(context -> executeRoute(context.getSource(), runtime,
                            StringArgument.getString(context, "namespace")))))
                .then(Commands.literal("reload")
                    .executes(context -> executeReload(context.getSource(), runtime)))
                .then(Commands.literal("status")
                    .executes(context -> executeStatus(context.getSource(), runtime)))
                .then(Commands.literal("test")
                    .then(Commands.argument("namespace", StringArgument.string())
                        .executes(context -> executeTest(
                            context.getSource(),
                            runtime,
                            StringArgument.getString(context, "namespace")
                        ))))
        ));
    }

    private static int executeReload(CommandSourceStack source, DiscordAlertsRuntime runtime) {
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

    private static int executeRoute(CommandSourceStack source, DiscordAlertsRuntime runtime, String namespace) {
        if (namespace.isBlank()) {
            sendLine(source, "Enter a nonempty namespace.");
            return 0;
        }
        var resolution = runtime.previewRoute(namespace);
        var route = resolution.route();
        var webhook = resolution.webhook();
        sendLine(source, "Matched route: " + resolution.matchedNamespace());
        sendLine(source, "Webhook: " + (webhook == null ? "none" : resolution.webhookName()));
        sendLine(source, "Color: " + (route.color() == null ? "alert severity" : route.color()));
        sendLine(source, "Mentions allowed: " + Boolean.TRUE.equals(route.allowedMentions()));
        String username = route.username() != null || webhook == null ? route.username() : webhook.username();
        sendLine(source, "Username: " + (username == null ? "webhook default" : username));
        sendLine(source, "Title: " + (route.title() == null ? "alert default" : route.title()));
        sendLine(source, "Footer: " + (route.footer() == null ? "discord-alerts" : route.footer()));
        sendLine(source, "Sending enabled: " + runtime.isEnabled());
        return webhook == null ? 0 : 1;
    }

    private static int executeStatus(CommandSourceStack source, DiscordAlertsRuntime runtime) {
        DiscordAlertsStatus status = runtime.status();
        sendLine(source, "Health: " + status.runtimeHealth());
        sendLine(source, "Config: " + status.configPath());
        sendLine(source, "Config healthy: " + status.configHealthy());
        sendLine(source, "Enabled: " + status.enabled());
        sendLine(source, "Accepting new alerts: " + status.acceptingAlerts());
        sendLine(source, "Webhooks: " + status.webhookCount());
        sendLine(source, "Routes: " + status.routeCount());
        sendLine(source, "Queue: " + status.queueDepth() + "/" + status.queueCapacity());
        var metrics = status.metrics();
        sendLine(source, "Delivered: " + metrics.delivered());
        sendLine(source, "Failed: " + metrics.failed());
        sendLine(source, "Retries: " + metrics.retries());
        String age = metrics.lastSuccess() == null ? "never"
            : Math.max(0, Duration.between(metrics.lastSuccess(), Instant.now()).toSeconds()) + " seconds ago";
        sendLine(source, "Last successful delivery: " + age);
        sendLine(source, "Dropped alerts: " + status.droppedAlerts());
        sendLine(source, "Last delivery error: " + status.lastDeliveryError());
        if (status.configError() != null && !status.configError().isBlank()) {
            sendLine(source, "Config error: " + status.configError());
        }
        return 1;
    }

    private static int executeTest(CommandSourceStack source, DiscordAlertsRuntime runtime, String namespace) {
        if (namespace.isBlank()) {
            sendLine(source, "Enter a nonempty namespace.");
            return 0;
        }
        var route = runtime.previewRoute(namespace);
        if (route.webhook() == null) {
            sendLine(source, "No webhook is configured for namespace `" + namespace + "`.");
            return 0;
        }
        AlertSubmissionResult result = runtime.trySend(
            Alert.builder(namespace)
                .title(TEST_ALERT_TITLE)
                .message(TEST_ALERT_MESSAGE)
                .severity(AlertSeverity.INFO)
                .actor(source.getTextName())
                .subject(namespace)
                .field("Matched Route", route.matchedNamespace())
                .field("Webhook", route.webhookName())
                .build()
        );
        if (result != AlertSubmissionResult.ACCEPTED) {
            sendLine(source, switch (result) {
                case DISABLED -> "Sending is disabled.";
                case QUEUE_FULL -> "The alert queue is full.";
                case SHUTTING_DOWN -> "The dispatcher is shutting down.";
                default -> "Could not queue the test alert.";
            });
            return 0;
        }
        sendLine(source, "Queued test alert for `" + namespace + "` via webhook `" + route.webhookName() + "`.");
        return 1;
    }

    private static void sendLine(CommandSourceStack source, String message) {
        source.sendSuccess(() -> Component.literal(message), false);
    }
}
