package example;

import net.fabricmc.api.DedicatedServerModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.LoggerFactory;

public final class ExampleMod implements DedicatedServerModInitializer {
    @Override
    public void onInitializeServer() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            String result = FabricLoader.getInstance().isModLoaded("discord-alerts")
                ? Alerts.serverStarted() : "ABSENT";
            LoggerFactory.getLogger("alerts-example").info("Example submission {}", result);
        });
    }
}
