package io.github.barenton.discordalerts;

import io.github.barenton.discordalerts.api.Alert;
import io.github.barenton.discordalerts.api.AlertSubmissionResult;
import io.github.barenton.discordalerts.api.DiscordAlertsService;
import io.github.barenton.discordalerts.config.ConfigValidationException;
import io.github.barenton.discordalerts.config.DiscordAlertsConfig;
import io.github.barenton.discordalerts.config.DiscordAlertsConfigLoader;
import io.github.barenton.discordalerts.dispatch.AlertDispatcher;
import io.github.barenton.discordalerts.dispatch.RouteResolution;
import io.github.barenton.discordalerts.dispatch.RouteResolver;
import io.github.barenton.discordalerts.dispatch.WebhookHttpClient;
import io.github.barenton.discordalerts.format.DiscordEmbedFormatter;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;

public final class DiscordAlertsRuntime implements DiscordAlertsService {
    private static final DiscordAlertsConfig INITIAL_CONFIG = DiscordAlertsConfig.disabled();
    private static final String INITIAL_CONFIG_ERROR = "Config not loaded yet.";

    private final Logger logger;
    private final DiscordAlertsConfigLoader configLoader;
    private final AtomicReference<DiscordAlertsRuntimeState> stateRef;
    private final AlertDispatcher dispatcher;

    private volatile String configError = INITIAL_CONFIG_ERROR;

    public DiscordAlertsRuntime(Logger logger) {
        this(
            logger,
            new DiscordAlertsConfigLoader(),
            new RouteResolver(),
            new DiscordEmbedFormatter(),
            new WebhookHttpClient()
        );
    }

    DiscordAlertsRuntime(
        Logger logger,
        DiscordAlertsConfigLoader configLoader,
        RouteResolver routeResolver,
        DiscordEmbedFormatter formatter,
        WebhookHttpClient webhookHttpClient
    ) {
        this.logger = logger;
        this.configLoader = configLoader;
        this.stateRef = new AtomicReference<>(new DiscordAlertsRuntimeState(INITIAL_CONFIG));
        this.dispatcher = new AlertDispatcher(
            logger,
            stateRef,
            routeResolver,
            formatter,
            webhookHttpClient
        );
    }

    public void initialize() {
        dispatcher.start();
        DiscordAlertsReloadResult reloadResult = reload();
        if (reloadResult.success()) {
            DiscordAlertsConfig config = stateRef.get().config();
            logger.info(
                "Loaded Discord Alerts config from {} (enabled={}, webhooks={}, routes={}).",
                configLoader.configPath(),
                config.enabled(),
                config.webhooks().size(),
                config.routes().size()
            );
            logger.debug(
                "Discord Alerts runtime is active (acceptingAlerts={}, queueCapacity={}, requestTimeoutMs={}).",
                dispatcher.acceptingAlerts(),
                config.queueCapacity(),
                config.requestTimeoutMs()
            );
        } else {
            logger.error("Discord Alerts config failed to load: {}", String.join(" | ", reloadResult.messages()));
        }
    }

    public DiscordAlertsReloadResult validate() {
        try {
            configLoader.readExisting();
            return new DiscordAlertsReloadResult(true, List.of("Configuration is valid. Active settings are unchanged."));
        } catch (ConfigValidationException exception) {
            return new DiscordAlertsReloadResult(false, exception.errors());
        } catch (IOException exception) {
            return new DiscordAlertsReloadResult(false, List.of("Cannot read " + configLoader.configPath()));
        }
    }

    public DiscordAlertsReloadResult reload() {
        try {
            DiscordAlertsConfig newConfig = configLoader.load();
            if (newConfig.workerThreads() > 1) {
                logger.warn("`worker_threads` is set to {}, but is deprecated and ignored. Delivery uses one worker.", newConfig.workerThreads());
            }

            DiscordAlertsRuntimeState next = new DiscordAlertsRuntimeState(newConfig);
            stateRef.set(next);
            configError = null;
            logger.debug(
                "Applied Discord Alerts config reload (enabled={}, deliveryTargets={}, webhooks={}, routes={}).",
                newConfig.enabled(),
                next.enabled(),
                newConfig.webhooks().size(),
                newConfig.routes().size()
            );

            return new DiscordAlertsReloadResult(
                true,
                List.of(
                    "Loaded " + newConfig.webhooks().size() + " webhooks.",
                    "Loaded " + newConfig.routes().size() + " routes.",
                    !newConfig.enabled() ? "Sending is disabled."
                        : next.enabled() ? "Sending is enabled."
                        : "Sending is enabled, but no routes select a webhook."
                )
            );
        } catch (ConfigValidationException exception) {
            configError = String.join(" | ", exception.errors());
            logger.warn("Discord Alerts config reload failed validation; keeping the previous runtime state active.");
            return new DiscordAlertsReloadResult(false, exception.errors());
        } catch (IOException exception) {
            configError = exception.getMessage();
            logger.warn("Discord Alerts config reload failed to read {}; keeping the previous runtime state active.", configLoader.configPath());
            return new DiscordAlertsReloadResult(false, List.of("Failed to read config: " + exception.getMessage()));
        }
    }

    public RouteResolution previewRoute(String namespace) {
        return dispatcher.previewRoute(namespace);
    }

    public DiscordAlertsStatus status() {
        DiscordAlertsRuntimeState state = stateRef.get();
        DiscordAlertsConfig config = state.config();
        return new DiscordAlertsStatus(
            state.enabled(),
            dispatcher.acceptingAlerts(),
            config.webhooks().size(),
            config.routes().size(),
            dispatcher.queueDepth(),
            config.queueCapacity(),
            dispatcher.droppedCount(),
            dispatcher.metrics(),
            dispatcher.lastDeliveryError(),
            configError,
            configLoader.configPath()
        );
    }

    public void shutdown() {
        DiscordAlertsConfig config = stateRef.get().config();
        logger.debug(
            "Shutting down Discord Alerts runtime (queueDepth={}, acceptingAlerts={}, flushTimeoutMs={}).",
            dispatcher.queueDepth(),
            dispatcher.acceptingAlerts(),
            config.shutdownFlushTimeoutMs()
        );
        dispatcher.shutdown(config.shutdownFlushTimeoutMs());
    }

    @Override
    public void send(Alert alert) {
        dispatcher.send(alert);
    }

    @Override
    public AlertSubmissionResult trySend(Alert alert) {
        return dispatcher.trySend(alert);
    }

    @Override
    public boolean isEnabled() {
        return dispatcher.isEnabled();
    }
}
