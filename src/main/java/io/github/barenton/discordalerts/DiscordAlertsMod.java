package io.github.barenton.discordalerts;

import io.github.barenton.discordalerts.api.DiscordAlerts;
import io.github.barenton.discordalerts.command.DiscordAlertsCommand;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class DiscordAlertsMod implements ModInitializer {
    private static final String LOGGER_NAME = "discord-alerts";
    private static final Logger LOGGER = LoggerFactory.getLogger(LOGGER_NAME);

    private DiscordAlertsRuntime runtime;

    @Override
    public void onInitialize() {
        runtime = new DiscordAlertsRuntime(LOGGER);
        DiscordAlerts.install(runtime);
        runtime.initialize();
        DiscordAlertsCommand.register(runtime);
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> runtime.shutdown());
    }
}
