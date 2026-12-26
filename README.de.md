# Pantheon

[English](README.md) · **Deutsch**

Pantheon ist eine Bibliothek für Paper-Plugins in einem Minecraft-Netzwerk. Sie bündelt, was fast jedes Plugin
braucht und Bukkit nicht mitbringt: persistente Spielerdaten, Mehrsprachigkeit, Spieler auf anderen Servern und ein
Audit-Log. Ein zentraler Dienst, [Agora](docs/agora.md), hält Daten und Presence für alle Server zusammen.
Plugins sprechen nur mit der API, nie mit einer Datenbank.

```java
Pantheon pantheon = Pantheon.get(this);
LocalPanPlayer player = pantheon.getPlayer(event.getPlayer());

player.data().inc(COINS, 50);                         // atomar in der Datenbank, ohne Warten
player.sendMessage(ShopMessage.BOUGHT, arg("kit", "vip"));
```

## Key Features

- **Spielerdaten ohne SQL**: typisierte Felder als Konstanten, atomare Operationen (`inc`, `transfer`) laufen in der
  Datenbank. Daten sind vor dem `PlayerJoinEvent` geladen, Lesen ist synchron. → [docs/data.md](docs/data.md)
- **Netzwerkweite Spieler**: `PanPlayer` gilt für jeden Spieler im Netzwerk, auch auf einem anderen Server:
  Nachrichten senden, Standort abfragen, teleportieren, Server wechseln.
  `PlayerNetworkJoinEvent`, `PlayerServerSwitchEvent` und `PlayerNetworkQuitEvent` melden jedem Server, wer kommt,
  wechselt und geht. → [docs/player.md](docs/player.md)
- **Language API**: Nachrichten-Keys als Enum, YAML-Sprachdateien pro Plugin, MiniMessage, jeder Empfänger in seiner
  Sprache, Spielereingaben sicher per Default. → [docs/language.md](docs/language.md)
- **Einheitliches Theme**: `theme.yml` pro Server bestimmt die Stile (`<success>`, `<deny>`, `<h1>` …) für alle Plugins.
- **Ranglisten und Abfragen**: `query().sortBy(...).limit(...)`, `rank(...)`, Indizes auf Feldern.
- **Stores** für alles, was nicht am Spieler hängt (Clans, Shops …), optional komplett im Speicher.
- **Audit-Log**: Einträge pro Spieler, Chat und Commands werden automatisch erfasst, 14 Tage Zeitachse.
  → [docs/audit_log.md](docs/audit_log.md)
- **Thread-sicher, wenig Futures**: Ein `CompletableFuture` gibt es nur, wo wirklich ein anderer Server antworten muss.
- **Paper und Velocity**: je ein Plugin-Jar, dazu der eigenständige `agora-client` für Projekte ohne Minecraft
  (z. B. [Pantebex](docs/pantebex.md)).
- **Memory-Backend** für Tests und lokale Entwicklung, ganz ohne Agora.

Voraussetzungen: Java 25, Paper 26.3 bzw. Velocity 4.3.

## Installation

### Server

1. `pantheon-paper-<version>.jar` (und für den Proxy `pantheon-velocity-<version>.jar`) aus den
   [Releases](https://github.com/KalypzoMC/pantheon/releases) in den `plugins`-Ordner legen.
2. Verbindung zu Agora über Umgebungsvariablen oder `plugins/Pantheon/config.yml` setzen:

   | Variable                 | `config.yml`    | Bedeutung                                         |
   |--------------------------|-----------------|---------------------------------------------------|
   | `PANTHEON_AGORA_ADDRESS` | `agora-address` | Adresse von Agora, z. B. `agora:9090`             |
   | `PANTHEON_NODE_ID`       | `node-id`       | Eindeutiger Name des Servers, wie in der Proxy-Liste |
   | `PANTHEON_AGORA_TOKEN`   | `agora-token`   | Token dieses Servers                              |
   | `PANTHEON_BACKEND`       | `backend`       | `agora` (Default) oder `memory` für lokale Tests  |

   Details und alle Optionen: [docs/pantheon.md](docs/pantheon.md#agora-verbindung).

### Plugin-Abhängigkeit

Die API liegt auf Maven Central. Zur Laufzeit stellt das Pantheon-Plugin sie bereit, deshalb nur zum Kompilieren
einbinden. Aktuelle Version: siehe [Releases](https://github.com/KalypzoMC/pantheon/releases).

**Gradle (Kotlin DSL)**

```kotlin
repositories {
    mavenCentral()
    // nur für -SNAPSHOT-Versionen:
    maven("https://central.sonatype.com/repository/maven-snapshots/")
}

dependencies {
    compileOnly("de.kalypzo:pantheon-api:0.3.0")
    // optional: LanguageAssertions für Tests auf fehlende Übersetzungen
    testImplementation(testFixtures("de.kalypzo:pantheon-api:0.3.0"))
}
```

**Maven**

```xml
<repositories>
    <!-- nur für -SNAPSHOT-Versionen -->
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

Im `plugin.yml` des eigenen Plugins:

```yaml
depend: [Pantheon]
```

Veröffentlichte Artefakte: `de.kalypzo:pantheon-api`, `de.kalypzo:pantheon-core`, `de.kalypzo:agora-client`.

## Quick Start

Ein Plugin, das Spielern beim Join Münzen gutschreibt und ihnen den Kontostand in ihrer Sprache zeigt.

**1. Felder deklarieren**: einmal als Konstanten, Namen aus `[a-z0-9_]`.

```java
public final class EconomyData {
    public static final DataNamespace ECONOMY = DataNamespace.of("economy");
    public static final Field<Long> COINS = ECONOMY.ofLong("coins", 0L);
}
```

**2. Nachrichten deklarieren**: Keys sind Code, die Bedeutung (`SUCCESS`, `DENY` …) steht bei der Deklaration.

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

**3. Sprachdateien** unter `src/main/resources/lang/<plugin-name-kleingeschrieben>_<locale>.yml`:

```yaml
# lang/economy_de_DE.yml
economy:
  welcome-bonus: "+<amount> Münzen! Kontostand: <highlight><coins></highlight>"
```

```yaml
# lang/economy_en_US.yml
economy:
  welcome-bonus: "+<amount> coins! Balance: <highlight><coins></highlight>"
```

**4. Verwenden**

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

        player.data().inc(EconomyData.COINS, 10);           // Daten sind beim Join schon geladen
        long coins = player.data().get(EconomyData.COINS);  // synchron

        player.sendMessage(EconomyMessage.WELCOME_BONUS, arg("amount", 10), arg("coins", coins));
    }
}
```

Weiter geht es mit Überweisungen (`pantheon.players().transfer(...)`), Ranglisten, Stores und Nachrichten an Spieler
auf anderen Servern in [docs/data.md](docs/data.md) und [docs/player.md](docs/player.md).

## Dokumentation

| Dokument                                         | Inhalt                                            |
|--------------------------------------------------|---------------------------------------------------|
| [pantheon.md](docs/pantheon.md)                  | Einstieg, Konfiguration, Theme, Lebenszyklus      |
| [player.md](docs/player.md)                      | `PanPlayer`, Serverwechsel, Threads und Futures   |
| [data.md](docs/data.md)                          | Felder, Dokumente, Stores, Abfragen, Überweisungen |
| [language.md](docs/language.md)                  | Sprachdateien, Platzhalter, Kanäle, Message-Types |
| [audit_log.md](docs/audit_log.md)                | Audit-Log und Zeitachse                           |
| [agora.md](docs/agora.md)                        | Der Netzwerkdienst hinter Pantheon                |
| [benchmark.md](docs/benchmark.md)                | Messungen und Grenzen                             |

## Bauen

```bash
./gradlew build                 # Unit- und Integrationstests (Docker für Testcontainers nötig)
./gradlew :paper:runServer      # lokaler Paper-Server mit Pantheon
./gradlew :core:benchmark       # JMH-Benchmarks, siehe docs/benchmark.md
```

## Lizenz

[MIT](LICENSE)
