# Discord Alerts

Discord Alerts sends events from Fabric server mods to Discord webhooks. Each mod supplies an event name such as `alias.created`. Server admins choose which names go to which channels in `config/discord-alerts.toml`.

The server needs Minecraft 1.21.11, Java 21, Fabric Loader and Fabric API. Webhook requests run on a background thread. Routes inherit settings from their parent namespaces and from `[defaults]`. Mentions are disabled by default.

## Server Setup

1. Install a Java 21 runtime.
2. Run a Fabric server for Minecraft `1.21.11`.
3. Put this mod jar and `fabric-api` in the server `mods/` directory.
4. Start the server once to generate `config/discord-alerts.toml`.
5. Edit the config, add at least one webhook, then set `enabled = true`.
6. Use `/discordalerts reload` or restart the server.

## Example Config

```toml
enabled = true
server_name = "Example SMP"
queue_capacity = 1000
worker_threads = 1
connect_timeout_ms = 5000
request_timeout_ms = 10000
shutdown_flush_timeout_ms = 3000

[defaults]
footer = "discord-alerts"
allowed_mentions = false

[webhooks.main]
url = "https://discord.com/api/webhooks/..."
username = "Server Alerts"

[routes."alias"]
webhook = "main"
color = 3447003
title = "Alias Event"

[routes."alias.deleted"]
mention = "<@&123456789012345678>"
color = 15158332
```

Routing uses longest-prefix matching. An alert for `alias.deleted.user` matches `alias.deleted` before `alias`.

`defaults.webhook` is optional. If you leave it unset, only routes that resolve to an explicit webhook will deliver. That lets you emit broad namespaces in code while only posting selected ones to Discord.

## In-Game Commands

- `/discordalerts status` shows runtime health, queue depth, dropped alerts, config status, and the last delivery error.
- `/discordalerts reload` reloads `config/discord-alerts.toml` atomically.
- `/discordalerts test <namespace>` queues a synthetic alert for that namespace.

## API Example

Other mods should use the public facade at `io.github.barenton.discordalerts.api.DiscordAlerts`.

```java
import io.github.barenton.discordalerts.api.Alert;
import io.github.barenton.discordalerts.api.AlertSeverity;
import io.github.barenton.discordalerts.api.DiscordAlerts;

DiscordAlerts.get().send(
    Alert.builder("alias.created")
        .title("Alias Created")
        .message("A new alias was registered.")
        .severity(AlertSeverity.INFO)
        .actor("Console")
        .subject("spawn")
        .field("Owner", "Barenton")
        .build()
);
```

Call the API only when Discord Alerts is installed. A disabled server ignores new alerts.

## Building

Run `./gradlew build` with JDK 21. Use `./gradlew test` for the test suite or `./gradlew runServer` for a local Fabric server.
