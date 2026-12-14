# Adding Discord Alerts to a Fabric mod

The server mod provides `io.github.barenton.discordalerts.api` at runtime. Compile against the API jar and leave it out of your mod jar.

For local development, run `./gradlew publishToMavenLocal` in the Discord Alerts checkout. Add the following to your mod’s `build.gradle`.

```groovy
repositories {
    mavenLocal()
}

dependencies {
    compileOnly "io.github.barenton:discord-alerts-api:1.1.0"
}
```

For published versions, see the [GitHub Packages configuration](DEVELOPMENT.md#publication).

## Required dependency

Declare `"discord-alerts": ">=1.1.0"` under `depends` in your server mod’s `fabric.mod.json`. You can then call the [example sender](../README.md#sending-an-alert-from-a-mod) directly.

## Optional dependency

Keep Discord Alerts imports and types in a separate class. Check for the mod before calling that class from server code.

```java
if (net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("discord-alerts")) {
    EconomyAlerts.taxUpdated("5%");
}
```

The [example mod](../example/src/main/java/example/) shows this split. Its [metadata](../example/src/main/resources/fabric.mod.json) excludes older versions that lack `AlertSource`. If the mod is absent, the API classes are absent too.

## Submission

Use lowercase, dot-separated event names. A cached `DiscordAlerts.source("economy")` prefixes each event and looks up the current service on every call. For fully qualified names use `DiscordAlerts.get().send(alert)` directly. Before initialization, `get()` returns a no-op service.

Both forms support `trySend(alert)`. The result describes admission only.

| Result | Meaning |
| --- | --- |
| `ACCEPTED` | Queued for delivery. |
| `DISABLED` | Sending is disabled or the service has yet to initialize. |
| `NO_ROUTE` | No webhook matched the event. |
| `QUEUE_FULL` | The queue reached capacity. |
| `SHUTTING_DOWN` | The server stopped accepting alerts. |
| `UNCONFIRMED` | An older service handled the call without reporting admission. |

Only the `api` package is supported for integrations. Its version follows semantic versioning independently of the Minecraft target.
