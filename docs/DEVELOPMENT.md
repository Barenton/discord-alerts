# Building Discord Alerts

Install JDK 25 and Python 3.11 or newer. Run these commands from the repository root.

## Build and test

```sh
./gradlew build publishAllPublicationsToLocalBuildRepository
./gradlew -p example build
```

The first command runs the tests and API check, writes jars to `build/libs/` and publishes them to `build/repository/`. The example resolves its compile-only API dependency from that repository.

Use `./gradlew test` for unit and HTTP tests, `./gradlew runServer` for a manual server session and `./gradlew genSources` to inspect Minecraft sources.

## Dedicated server tests

After accepting the [Minecraft EULA](https://aka.ms/MinecraftEULA), run the following command.

```sh
MINECRAFT_EULA=true python3 scripts/server_smoke.py
```

The example starts on three temporary servers with Discord Alerts absent, disabled and enabled. The enabled run checks validation, routing and status, and posts to a local HTTP receiver. All three servers bind to loopback. Add `--offline` to use cached Gradle dependencies.

## API changes

`./gradlew checkApi` compares JDK 25 public signatures from the API jar with `api-signatures.txt`. Review the diff for source and binary compatibility. Cover behavior changes with tests.

After an intentional change, update `api_version` in `gradle.properties`, then generate and review the new baseline.

```sh
./gradlew apiJar
version=$(sed -n 's/^api_version=//p' gradle.properties)
python3 scripts/check_api.py "build/libs/discord-alerts-api-$version.jar" --write
git diff -- api-signatures.txt
```

Commit the baseline with the API change and its consumer tests.

## Publication

GitHub Actions runs verification for pushes, pull requests and manual builds. Set the repository variable `MINECRAFT_EULA=true` only after accepting the EULA for the test servers. The release job requires passing verification and compares the rebuilt jars byte for byte with the verified artifacts.

Push a matching tag to publish that component to GitHub Packages and attach its jars to a GitHub release. The two tags are independent so a Minecraft backport can reuse an existing API.

| Example tag | Maven coordinate |
| --- | --- |
| `api-v1.1.0` | `io.github.barenton:discord-alerts-api:1.1.0` |
| `v0.1.0+mc26.4` | `io.github.barenton:discord-alerts:0.1.0+mc26.4` |

After publication, authorized consumers can replace `mavenLocal()` with the following repository. Set the two environment variables outside the checkout.

```groovy
maven {
    url = uri("https://maven.pkg.github.com/barenton/discord-alerts")
    credentials {
        username = System.getenv("GITHUB_ACTOR")
        password = System.getenv("GITHUB_PACKAGES_TOKEN")
    }
    content { includeGroup "io.github.barenton" }
}
```
