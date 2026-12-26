# Pantheon

**English** · [Deutsch](README.de.md)

Pantheon is a library for Paper plugins in a Minecraft network. It bundles what almost every plugin needs and Bukkit
does not provide: persistent player data, multiple languages, players on other servers and an audit log. A central
service, [Agora](docs/agora.md), holds data and presence for all servers. Plugins only talk to the API, never to a
database.

```java
Pantheon pantheon = Pantheon.get(this);
LocalPanPlayer player = pantheon.getPlayer(event.getPlayer());

player.data().inc(COINS, 50);                         // atomic in the database, no waiting
player.sendMessage(ShopMessage.BOUGHT, arg("kit", "vip"));
```

## Key Features

- **Player data without SQL**: typed fields as constants, atomic operations (`inc`, `transfer`) run in the database.
  Data is loaded before the `PlayerJoinEvent`, reads are synchronous. → [docs/data.md](docs/data.md)
- **Network-wide players**: `PanPlayer` works for every player in the network, even on another server: send
  messages, look up their location, teleport, switch servers. `PlayerNetworkJoinEvent`,
  `PlayerServerSwitchEvent` and `PlayerNetworkQuitEvent` tell every server who comes, moves and goes. → [docs/player.md](docs/player.md)
- **Language API**: message keys as an enum, YAML language files per plugin, MiniMessage, every recipient in their own
  language, player input safe by default. → [docs/language.md](docs/language.md)
- **Shared theme**: one `theme.yml` per server defines the styles (`<success>`, `<deny>`, `<h1>` …) for all plugins.
- **Leaderboards and queries**: `query().sortBy(...).limit(...)`, `rank(...)`, indexes on fields.
- **Stores** for everything not tied to a player (clans, shops …), optionally kept entirely in memory.
- **Audit log**: entries per player, chat and commands are recorded automatically, 14-day timeline.
  → [docs/audit_log.md](docs/audit_log.md)
- **Thread-safe, few futures**: you only get a `CompletableFuture` where another server really has to answer.
- **Paper and Velocity**: one plugin jar each, plus the standalone `agora-client` for projects without Minecraft
  (e.g. [Pantebex](docs/pantebex.md)).
- **Memory backend** for tests and local development, without Agora.

Requirements: Java 25, Paper 26.3 or Velocity 4.3.

## Installation

### Server

1. Put `pantheon-paper-<version>.jar` (and `pantheon-velocity-<version>.jar` for the proxy) from the
   [Releases](https://github.com/KalypzoMC/pantheon/releases) into the `plugins` folder.
2. Configure the connection to Agora with environment variables or `plugins/Pantheon/config.yml`:

   | Variable                 | `config.yml`    | Meaning                                              |
   |--------------------------|-----------------|------------------------------------------------------|
   | `PANTHEON_AGORA_ADDRESS` | `agora-address` | Address of Agora, e.g. `agora:9090`                  |
   | `PANTHEON_NODE_ID`       | `node-id`       | Unique name of the server, as in the proxy list      |
   | `PANTHEON_AGORA_TOKEN`   | `agora-token`   | Token of this server                                 |
   | `PANTHEON_BACKEND`       | `backend`       | `agora` (default) or `memory` for local tests        |

   Details and all options: [docs/pantheon.md](docs/pantheon.md#agora-verbindung).

### Plugin dependency

The API is on Maven Central. At runtime the Pantheon plugin provides it, so only add it for compilation. Current
version: see [Releases](https://github.com/KalypzoMC/pantheon/releases).

**Gradle (Kotlin DSL)**

```kotlin
repositories {
    mavenCentral()
    // only for -SNAPSHOT versions:
    maven("https://central.sonatype.com/repository/maven-snapshots/")
}

dependencies {
    compileOnly("de.kalypzo:pantheon-api:0.3.0")
    // optional: LanguageAssertions for tests on missing translations
    testImplementation(testFixtures("de.kalypzo:pantheon-api:0.3.0"))
}
```

**Maven**

```xml
<repositories>
    <!-- only for -SNAPSHOT versions -->
    <repository>
        <id>central-snapshots</id>
        <url>https://central.sonatype.com/repository/maven-snapshots/</url>
        <snapshots><enabled>true</enabled></snapshots>
    </repository>
</repositories>

<dependencies>
    <dependency>
        <groupId>de.kalypzo</groupId>
        <artifactId>pantheon-api</artifactId>
        <version>0.3.0</version>
        <scope>provided</scope>
    </dependency>
</dependencies>
```

In your plugin's `plugin.yml`:

```yaml
depend: [Pantheon]
```

Published artifacts: `de.kalypzo:pantheon-api`, `de.kalypzo:pantheon-core`, `de.kalypzo:agora-client`.

## Quick Start

A plugin that credits players with coins on join and shows them their balance in their language.

**1. Declare fields**: once, as constants, names from `[a-z0-9_]`.

```java
public final class EconomyData {
    public static final DataNamespace ECONOMY = DataNamespace.of("economy");
    public static final Field<Long> COINS = ECONOMY.ofLong("coins", 0L);
}
```

**2. Declare messages**: keys are code, the meaning (`SUCCESS`, `DENY` …) is part of the declaration.

```java
public enum EconomyMessage implements MessageKey {
    WELCOME_BONUS("economy.welcome-bonus", MessageType.SUCCESS);

    private final String key;
    private final MessageType type;

    EconomyMessage(String key, MessageType type) {
        this.key = key;
        this.type = type;
    }

    @Override public String key() { return key; }
    @Override public MessageType type() { return type; }
}
```

**3. Language files** under `src/main/resources/lang/<plugin-name-lowercase>_<locale>.yml`:

```yaml
# lang/economy_en_US.yml
economy:
  welcome-bonus: "+<amount> coins! Balance: <highlight><coins></highlight>"
```

```yaml
# lang/economy_de_DE.yml
economy:
  welcome-bonus: "+<amount> Münzen! Kontostand: <highlight><coins></highlight>"
```

**4. Use them**

```java
import static de.kalypzo.pantheon.language.Arg.arg;

public final class EconomyPlugin extends JavaPlugin implements Listener {
    private Pantheon pantheon;

    @Override
    public void onEnable() {
        pantheon = Pantheon.get(this);
        getServer().getPluginManager().registerEvents(this, this);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        LocalPanPlayer player = pantheon.getPlayer(event.getPlayer());

        player.data().inc(EconomyData.COINS, 10);           // data is already loaded on join
        long coins = player.data().get(EconomyData.COINS);  // synchronous

        player.sendMessage(EconomyMessage.WELCOME_BONUS, arg("amount", 10), arg("coins", coins));
    }
}
```

Transfers (`pantheon.players().transfer(...)`), leaderboards, stores and messages to players on other servers are
covered in [docs/data.md](docs/data.md) and [docs/player.md](docs/player.md).

## Documentation

The detailed documentation is currently written in German.

| Document                                         | Contents                                          |
|--------------------------------------------------|---------------------------------------------------|
| [pantheon.md](docs/pantheon.md)                  | Getting started, configuration, theme, lifecycle  |
| [player.md](docs/player.md)                      | `PanPlayer`, server switches, threads and futures |
| [data.md](docs/data.md)                          | Fields, documents, stores, queries, transfers     |
| [language.md](docs/language.md)                  | Language files, placeholders, channels, message types |
| [audit_log.md](docs/audit_log.md)                | Audit log and timeline                            |
| [agora.md](docs/agora.md)                        | The network service behind Pantheon               |
| [benchmark.md](docs/benchmark.md)                | Measurements and limits                           |

## Building

```bash
./gradlew build                 # unit and integration tests (Docker required for Testcontainers)
./gradlew :paper:runServer      # local Paper server with Pantheon
./gradlew :core:benchmark       # JMH benchmarks, see docs/benchmark.md
```

## License

[MIT](LICENSE)
