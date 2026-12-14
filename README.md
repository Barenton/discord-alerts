# Discord Alerts

Discord Alerts sends events from Fabric mods to Discord webhooks. Mods supply the event name and details. Server admins decide which events go to which channel.

For example, you can send every `economy` event to a staff channel and give `economy.tax.updated` its own title and color. The economy mod never needs the webhook URL.

## Server setup

This build targets Minecraft 26.4 with Java 25, Fabric Loader 0.20.1 and Fabric API 0.169.3+26.4. Only the server needs Discord Alerts.

1. Put the Discord Alerts mod jar and Fabric API in `mods/`. Start the server once.
2. Edit `config/discord-alerts.toml`. Replace the example URL below with your webhook URL. Keep this file private.
3. Run `/discordalerts validate`, then `/discordalerts reload`.
4. Run `/discordalerts test economy.tax.updated` to send a test message.

```toml
enabled = true
server_name = "Survival"

[webhooks.staff]
url = "https://discord.com/api/webhooks/..."
username = "Server Alerts"

[routes.economy]
webhook = "staff"

[routes."economy.tax.updated"]
title = "Tax rate changed"
color = 3447003
```

The tax route inherits the staff webhook from `economy`. Quote names that contain dots so TOML treats the whole name as one key. Without a matching route or a `defaults.webhook`, Discord Alerts skips the event.

## Admin commands

| Command | Effect |
| --- | --- |
| `/discordalerts validate` | Check the file on disk without applying it. |
| `/discordalerts reload` | Apply the file. A failed reload keeps the previous settings. |
| `/discordalerts route <namespace>` | Show the active route, webhook name and inherited settings without posting. |
| `/discordalerts test <namespace>` | Queue a test message using the active route. |
| `/discordalerts status` | Show queue depth, delivery counts, retries, drops and recent errors. |

## Sending an alert from a mod

Use your mod ID as the prefix. This example sends `economy.tax.updated` through the route above.

```java
import io.github.barenton.discordalerts.api.Alert;
import io.github.barenton.discordalerts.api.AlertSource;
import io.github.barenton.discordalerts.api.DiscordAlerts;

final class EconomyAlerts {
    private static final AlertSource ALERTS = DiscordAlerts.source("economy");

    static void taxUpdated(String rate) {
        ALERTS.send(Alert.builder("tax.updated")
            .field("New rate", rate)
            .build());
    }
}
```

Use `trySend` when you need to know whether the queue accepted an alert. Delivery runs in the background.

- [Configuration and delivery](docs/CONFIGURATION.md)
- [Adding Discord Alerts to a mod](docs/INTEGRATION.md)
- [Example Fabric mod](example/)
- [Building, testing and releasing](docs/DEVELOPMENT.md)

[MIT license](LICENSE.txt)
