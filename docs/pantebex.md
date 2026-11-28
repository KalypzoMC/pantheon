# Pantebex

> Status: **Entwurf.** Pantebex ist ein eigenes Projekt außerhalb dieses Repos. Hier steht, wie es Pantheon und
> [Agora](agora.md) nutzt, damit beide Seiten zusammenpassen.

Pantebex liefert Tebex-Bestellungen ohne das Tebex-Plugin aus. Ein kleiner Dienst nimmt die
[Webhooks](https://docs.tebex.io/developers/webhooks/overview) von Tebex an, legt jede Bestellung in einem Store ab und
schreibt sie in die Spielerdaten des Empfängers. Agora schickt diese Änderung sofort an den Server, auf dem der Spieler
gerade ist. Dort liefert das Paper-Plugin aus. Es gibt kein Polling, keine Wartezeit und keine Tebex-API-Aufrufe vom
Server aus.

```
Tebex ──webhook──▶ pantebex-service ──gRPC (agora-client)──▶ Agora ──DocChanged──▶ Paper: pantebex-paper
                     │ Create pantebex:orders/<tbx-…>                                 │ onChange(PENDING_ORDERS)
                     └ Apply  add pending_orders += tbx-…                             │ oder PlayerJoinEvent
                                                                                       ├ PantebexOrderEvent (async)
                                                                                       ├ default-actions
                                                                                       └ product actions
```

---

## Inhalt

1. [Projekt und Module](#1-projekt-und-module)
2. [Daten](#2-daten)
3. [Der Dienst](#3-der-dienst)
4. [Das Plugin](#4-das-plugin)
5. [deliver.yml](#5-deliveryml)
6. [Das Event](#6-das-event)
7. [Ablauf einer Auslieferung](#7-ablauf-einer-auslieferung)
8. [Fehlerfälle](#8-fehlerfälle)
9. [Betrachtete Ansätze](#9-betrachtete-ansätze)
10. [Entscheidungen und offene Fragen](#10-entscheidungen-und-offene-fragen)

---

## 1. Projekt und Module

Repo `pantebex`, Gradle, Java 21, zwei Module:

| Modul             | Inhalt                                                                                   | Abhängigkeiten                         |
|-------------------|------------------------------------------------------------------------------------------|----------------------------------------|
| `pantebex-service` | Webhook-Empfänger, schreibt über Agora                                                   | `de.kalypzo:agora-client`, Gson, `sqlite-jdbc`, JDK `HttpServer` |
| `pantebex-paper`  | Paper-Plugin, liefert aus                                                                | `compileOnly` `pantheon-api` und Paper  |

Es gibt kein gemeinsames Modul. Der Dienst baut die paar `FieldSpec`s (§2) von Hand. Die Namen stehen in diesem
Dokument und sind damit der Vertrag.

---

## 2. Daten

Alles liegt im Namespace `pantebex`.

### Spielerfeld

```java
public static final DataNamespace PANTEBEX = DataNamespace.of("pantebex");
/** Bestellungen, die dieser Spieler noch bekommen soll. Werte sind Tebex transaction_ids. */
public static final Field<Set<String>> PENDING_ORDERS = PANTEBEX.ofSet("pending_orders", String.class);
```

Auf der Leitung (`FieldSpecs.of`) entspricht das dem folgenden `FieldSpec`. Der Dienst muss es **genau so** schicken,
denn ein anderer Typ oder Default ist ein anderes Feld ([data.md §7](data.md#7-felder-ändern-sich)):

```
FieldSpec { namespace: "pantebex", name: "pending_orders", type: SET, default_value: { list_value: [] } }
```

### Store `pantebex:orders`

Ein Dokument pro Bestellung, Id = `transaction_id` (`tbx-…`).

| Feld          | Typ     | Wer schreibt | Bedeutung                                                                 |
|---------------|---------|--------------|---------------------------------------------------------------------------|
| `raw`         | STRING  | Dienst       | Body des `payment.completed`-Webhooks, unverändert                        |
| `status`      | LONG    | Dienst       | Tebex-Status-Id: `1` Complete, `2` Refund, `3` Chargeback, … (Default `0`) |
| `received_at` | INSTANT | Dienst       | Eingang des Webhooks                                                       |
| `recipients`  | LIST&lt;STRING&gt; | Dienst | UUIDs der Empfänger, siehe `payment.completed` in §3. `Create` leitet den Typ aus dem Wert ab, deshalb LIST |
| `claimed`     | SET&lt;UUID&gt;   | Plugin | Empfänger, deren Auslieferung gerade läuft (Sperre)                       |
| `delivered`   | SET&lt;STRING&gt; | Plugin | Ausgelieferte Produkte, je Eintrag `<uuid>:<product_id>`                 |

Das Plugin liest Produkte, Mengen und Variablen aus `raw` mit Gson, das Paper mitbringt. So muss der Dienst keine
Records von Hand kodieren, und ein neues Tebex-Feld kommt ohne Schemaänderung an.

### Store `pantebex:delivery_attempts`

Ein Dokument pro Versuch und Produkt, Id = zufällige UUID. Nur das Plugin schreibt hier, und jeder Versuch ist ein
neues Dokument. Es gibt also nie zwei Schreiber auf demselben Dokument.

| Feld             | Typ     | Bedeutung                                                                 |
|------------------|---------|---------------------------------------------------------------------------|
| `transaction_id` | STRING  | Bestellung (Index)                                                        |
| `product_id`     | LONG    | Tebex-Produkt-Id; `0` bei Einträgen für die ganze Bestellung (`cancelled_event`) |
| `player`         | UUID    | Empfänger (Index)                                                         |
| `type`           | ENUM    | `FULFILMENT`, `CANCELLED_EVENT`                                           |
| `plugin`         | STRING  | Name des Plugins, das ausgeliefert hat, oder `Pantebex` für deliver.yml   |
| `class_name`     | STRING  | Nur bei `CANCELLED_EVENT`: Klasse des Listeners, der abgebrochen hat       |
| `ctx`            | OBJECT  | `record Ctx(Map<String, String> values)`                                  |
| `server`         | STRING  | `PANTHEON_NODE_ID` des ausliefernden Servers, aus `System.getenv`, weil `PantheonConfig` ihn nicht zeigt |
| `timestamp`      | INSTANT | Zeitpunkt                                                                  |

Beispiele für `ctx`:

| Fall                                    | `ctx`                                                    |
|-----------------------------------------|----------------------------------------------------------|
| `fulfilment(plugin, id, "Rang gesetzt")` | `{comment: "Rang gesetzt"}`                              |
| `fulfilment(plugin, id, Map.of(...))`   | die übergebene Map                                       |
| deliver.yml hat ausgeliefert            | `{skippedActionCommon: "true", skippedActionProduct: "false"}` |

`ctx` ist `Map<String, String>`, weil Records in Pantheon keine `Map<String, Object>` tragen
(`RecordCodec`).

Die Indizes auf `transaction_id` und `player` deklariert das Plugin beim Start. Das ist idempotent
([data.md](data.md#indizes-sind-deklarationen)).

---

## 3. Der Dienst

Der Dienst ist ein Java-Prozess mit einem Endpoint `POST /tebex/webhook` und `GET /health`. Er nimmt einen Webhook an,
prüft ihn, legt ihn in eine lokale **Inbox** (SQLite) und antwortet sofort `200`. Ein Worker überträgt die Inbox dann
nach Agora. Ein Webhook, auf den einmal `200` kam, schickt Tebex nicht erneut, er darf also nicht mehr verloren gehen.
Ist der Dienst selbst nicht erreichbar oder antwortet er nicht mit 2xx, verlässt er sich darauf, dass Tebex den Webhook
später erneut zustellt ([Tebex-Doku](https://docs.tebex.io/developers/webhooks/overview)).

```
Tebex ─▶ prüfen ─▶ INSERT inbox (fsync) ─▶ 200
                          │
                Worker ◀──┘ ─▶ Agora (Create, Apply) ─▶ state = done
```

### Anbindung an Agora

- Der Dienst ist ein eigener Node mit eigenem Token: Zeile `pantebex=<token>` in `AGORA_TOKENS_FILE`
  ([agora.md §9](agora.md#9-verbindungen-und-sicherheit)).
- `NodeConfig.fromEnv(System.getenv())` liest `PANTHEON_AGORA_ADDRESS`, `PANTHEON_NODE_ID=pantebex` und
  `PANTHEON_AGORA_TOKEN`.
- `new AgoraConnection(config, NodeKind.PAPER, …)` wird **nicht** gestartet. Es gibt also keinen Node-Stream, kein
  Hello und keine Presence. Der Dienst nutzt nur `connection.stub()` für einfache Aufrufe (`Create`, `Apply`, `Load`).
  `stub()` braucht keinen Stream. Im Agora-Server verlangt nur `ClaimPresence` einen offenen Stream, Daten-Aufrufe
  nicht. Das ist aus dem Code gelesen, ein Smoke-Test bestätigt es (§10).
- Agora muss nicht erreichbar sein, damit Webhooks angenommen werden. Das übernimmt die Inbox (unten).

### Prüfung jedes Webhooks

Das ist die Vertrauensgrenze. Was hier durchkommt, wird ausgeliefert.

1. **IP:** Nur `18.209.80.3` und `54.87.231.232` (`PANTEBEX_IP_ALLOWLIST`, leer = aus). Andere IPs bekommen `404`.
   Hinter einem Reverse-Proxy prüft der Proxy die IP, und die Liste bleibt leer.
2. **Signatur:** `X-Signature` muss gleich `hex(HMAC-SHA256(key = TEBEX_WEBHOOK_SECRET, data = hex(SHA-256(rawBody))))`
   sein. Gehasht wird der rohe Body, verglichen mit `MessageDigest.isEqual`. Bei Abweichung kommt `403`, und nichts
   wird geschrieben.
3. **JSON parsen.** Ist es ungültig, kommt `400`.
4. **In die Inbox schreiben**, dann `200`. Scheitert das Schreiben (Platte voll, Datei gesperrt), kommt `503` mit
   Fehler-Log. Das ist der einzige Fall, in dem eine geprüfte Bestellung abgelehnt wird.

### Inbox

`$PANTEBEX_DATA_DIR/inbox.db`, SQLite mit `journal_mode=WAL` und `synchronous=FULL`, damit ein bestätigter Eintrag
einen Stromausfall übersteht. Das Verzeichnis muss ein persistentes Volume sein. Es läuft genau eine Instanz des
Dienstes, wie bei Agora.

```sql
CREATE TABLE inbox (
  seq            INTEGER PRIMARY KEY AUTOINCREMENT,
  webhook_id     TEXT    NOT NULL UNIQUE,   -- Tebex-id
  type           TEXT    NOT NULL,          -- payment.completed, payment.refunded, …
  transaction_id TEXT,                      -- für die Reihenfolge
  body           TEXT    NOT NULL,          -- roher, geprüfter Body
  received_at    INTEGER NOT NULL,
  state          TEXT    NOT NULL,          -- pending | done | dead
  attempts       INTEGER NOT NULL DEFAULT 0,
  next_try_at    INTEGER NOT NULL,
  last_error     TEXT
);
CREATE INDEX inbox_tx ON inbox (transaction_id);
```

- **Duplikate:** Ein zweiter Webhook mit derselben `id` wird nicht eingefügt (`INSERT OR IGNORE`), die Antwort ist
  trotzdem `200`.
- **Reihenfolge:** Ein Worker-Thread. Er nimmt den ältesten fälligen `pending`-Eintrag, aber nur, wenn es zur selben
  `transaction_id` keinen älteren offenen Eintrag gibt. Ausnahme: Ein offenes `payment.completed` geht immer vor allen
  anderen Typen derselben Transaktion, auch wenn es später ankam. Sonst würde ein Refund, der vor seiner Bestellung
  eintrifft, auf sie warten, während sie auf ihn wartet. Ein hängender Eintrag blockiert nur seine eigene Bestellung,
  nicht die Inbox.
- **Verarbeiten** heißt: die Schritte aus der Tabelle unten. Jeder Schritt ist idempotent. Bei einem Fehler wird der
  ganze Eintrag noch einmal verarbeitet, auch wenn er schon teilweise durch war.
- **Fehlerarten:**

  | Fehler                                                              | Verhalten                                          |
  |---------------------------------------------------------------------|----------------------------------------------------|
  | `UNAVAILABLE`, `DEADLINE_EXCEEDED`, `UNAUTHENTICATED`, `PERMISSION_DENIED` | Erneut, Backoff 1 s verdoppelnd bis 5 min, ohne Limit. Bei `UNAUTHENTICATED` zusätzlich Fehler-Log bei jedem Versuch |
  | Refund/Dispute für eine Bestellung, die es in Agora noch nicht gibt | Erneut wie oben, höchstens 7 Tage, dann `dead`      |
  | `INVALID_ARGUMENT`, nicht lesbarer Body, fehlende Pflichtfelder      | Sofort `dead`, Fehler-Log                          |

- **Aufräumen:** `done`-Einträge werden nach 30 Tagen gelöscht, `dead` nie. Ein Admin setzt `dead` nach einer
  Korrektur von Hand auf `pending` zurück.
- **`/health`** liefert `{pending, oldestPendingSeconds, dead}`. Der Status ist `200`, solange die Inbox schreibbar
  ist, sonst `503`. Ist der älteste offene Eintrag älter als 5 Minuten, loggt der Dienst einmal pro Minute eine
  Warnung.

### `payment.completed`

Was der Worker für einen Eintrag tut:

1. **Empfänger bestimmen.** Pro Produkt gilt `products[].username.id`, fehlt es, dann `customer.username.id`. Die Id
   wird als UUID gelesen, mit oder ohne Bindestriche. Mehrere Produkte können verschiedene Empfänger haben
   (Geschenke).
2. **`Create pantebex:orders/<transaction_id>`** mit `raw`, `status`, `received_at` und `recipients`.
   Idempotency-Key: `pantebex:create:<transaction_id>`. Existiert das Dokument schon, ist es ein erneut geschickter
   Webhook, und es geht trotzdem mit Schritt 3 weiter.
3. **Für jeden Empfänger `Apply` auf das Spielerdokument:** `add pending_orders <transaction_id>`.
   Idempotency-Key: `pantebex:pending:<transaction_id>:<uuid>`.
4. Eintrag auf `done`.

Schritt 3 darf beliebig oft laufen, auch nach Ablauf der 24 Stunden für Idempotency-Keys. Doppelte Auslieferung
verhindert nicht der Key, sondern `claimed`/`delivered` im Order-Dokument (§7). Ein erneut eingetragener, schon ausgelieferter
Eintrag wird beim nächsten Check nur entfernt.

Lässt sich kein Empfänger bestimmen, wird die Bestellung mit leeren `recipients` gespeichert, der Dienst loggt eine
Warnung, und der Eintrag ist `done`. Ein weiterer Versuch würde nichts ändern.

### Konfiguration

| Variable                 | Bedeutung                                              |
|--------------------------|--------------------------------------------------------|
| `PANTHEON_AGORA_ADDRESS` | wie auf den Nodes                                      |
| `PANTHEON_NODE_ID`       | `pantebex`                                             |
| `PANTHEON_AGORA_TOKEN`   | Token aus `AGORA_TOKENS_FILE`                          |
| `TEBEX_WEBHOOK_SECRET`   | Secret aus Tebex > Developers > Webhooks > Endpoints   |
| `PANTEBEX_PORT`          | Default `8080`                                         |
| `PANTEBEX_IP_ALLOWLIST`  | Default die beiden Tebex-IPs, leer = keine IP-Prüfung   |
| `PANTEBEX_DATA_DIR`      | Verzeichnis der Inbox, Default `/data`, muss persistent sein |

Fehlt `TEBEX_WEBHOOK_SECRET` oder eine Agora-Variable, oder ist
`PANTEBEX_DATA_DIR` nicht schreibbar, startet der Dienst nicht. Secrets und Token stehen nie im Log.

---

## 4. Das Plugin

`pantebex-paper` hängt von Pantheon ab (`depend: [Pantheon]`). Es reagiert an zwei Stellen:

- `pantheon.players().onChange(PENDING_ORDERS, (player, before, after) -> check(player))`. Das läuft auf dem
  Main-Thread, nur für Spieler auf diesem Server ([player.md §6](player.md#auf-änderungen-reagieren)).
- `PlayerJoinEvent` → `check(player)`. Ab hier sind die Spielerdaten garantiert geladen
  ([player.md §7](player.md#7-lebenszyklus)).

`check` nimmt jeden Eintrag aus `pending_orders`, der auf diesem Server nicht schon in Arbeit ist (lokales Set), und
startet dafür den Ablauf aus §7. Auch eine Bestellung, deren Event vorher abgebrochen wurde, ist dabei wieder dabei.
Sie wird also bei jedem Join und bei jeder Änderung an `pending_orders` erneut geprüft.

---

## 5. deliver.yml

`plugins/Pantebex/deliver.yml`. Wie `theme.yml` gehört die Datei dem Node. Sie darf sich zwischen Servern
unterscheiden: Ein Produkt, das hier keinen Eintrag hat und das kein Plugin ausliefert, wartet auf einen Server, auf
dem es einen hat (§7). `default-actions` sollten überall gleich sein.

```yaml
default-actions:              # für jedes Produkt, vor dessen eigenen actions
  - {type: chat, message: "<success>Danke für deinen Kauf von <highlight>{product_name}</highlight>!"}

products:
  - product_id: 6012345
    skip-default-action: false
    actions:
      - {type: title, title: "<h1>VIP", subtitle: "<p>gilt ab sofort", in: 10, stay: 60, out: 10}   # Ticks
      - {type: delay, duration: 40}                                                              # Ticks
      - {type: command, command: "lp user {uuid} parent add vip", executor: console}
      - {type: command, command: "spawn", executor: self}
```

| Action    | Felder                                   | Verhalten                                                        |
|-----------|------------------------------------------|------------------------------------------------------------------|
| `chat`    | `message`                                | MiniMessage mit den Theme-Tags des Nodes (Tag-Resolver aus `pantheon.theme().style(...)`, Pantheon liefert keinen fertigen) |
| `title`   | `title`, `subtitle`, `in`, `stay`, `out` | Zeiten in Ticks                                                  |
| `delay`   | `duration`                               | Ticks, die restlichen Actions laufen danach                       |
| `command` | `command`, `executor: self \| console`   | `self` als Spieler, `console` als Konsole                         |

**Platzhalter:** `{player}`, `{uuid}`, `{product_id}`, `{product_name}`, `{quantity}`, `{transaction_id}`. `{player}`
und `{uuid}` kommen vom Bukkit-Spieler auf diesem Server, nicht aus dem Webhook. Tebex-`variables` und `custom` füllt
der Käufer aus, deshalb landen sie in v1 nicht in Commands.

**Menge:** Zeilen desselben Produkts werden zu einem `OrderProduct` mit summierter Menge zusammengefasst. Die Actions
laufen einmal pro Produkt, `{quantity}` trägt die Menge. So ist `fulfilment(plugin, productId, …)` immer eindeutig.

Die Datei ist beim Start fertig geprüft: Unbekannte `type`s, fehlende Felder und doppelte `product_id`s sind ein Fehler
mit Zeilenangabe, und das Plugin startet nicht.

---

## 6. Das Event

```java
/** Eine Bestellung für einen Spieler auf diesem Server. Asynchron. */
public final class PantebexOrderEvent extends Event implements Cancellable {

    public LocalPanPlayer player();
    public String transactionId();
    public List<OrderProduct> products();      // nur die noch offenen Produkte dieses Empfängers
    public JsonObject raw();                    // der ganze Webhook

    /** Ein Plugin hat das Produkt selbst ausgeliefert. Schreibt einen FULFILMENT-Versuch mit ctx. */
    public void fulfilment(Plugin plugin, long productId, Map<String, String> ctx);
    public void fulfilment(Plugin plugin, long productId, String comment);   // ctx = {comment: …}

    public void setSkipConfiguredCommonActions(boolean skip);    // default-actions für alle Produkte überspringen
    public void setSkipConfiguredProductActions(boolean skip);   // actions der Produkte überspringen

    /** Bestellung bleibt in pending_orders. Wirkungslos, sobald jemand fulfilment(...) gerufen hat. */
    @Override public void setCancelled(boolean cancel);
}

public record OrderProduct(long id, String name, int quantity, Map<String, String> variables) {}
```

> **Vertrag für Plugins mit eigener Auslieferung:** Wer im Event etwas ausliefert, **muss** `fulfilment(...)` für
> jedes ausgelieferte Produkt aufrufen. Nur daran erkennt Pantebex, dass das Produkt erledigt ist. Ohne den Aufruf und
> ohne `deliver.yml`-Eintrag gilt es als „hier nicht auslieferbar“ und wird bei jedem Check erneut angeboten, also bei
> jedem Join, jedem Kauf und jedem doppelt zugestellten Webhook. Das Plugin liefert dann jedes Mal aus.
> `pending_orders` und `pantebex:orders` sind intern: Kein Plugin reagiert selbst auf deren Änderungen, denn dieselbe
> Bestellung kann dort mehrfach eingetragen werden (doppelter Webhook, `dispute.won`).
>
> Damit ein Verstoß auffällt: Bietet ein Server dasselbe Produkt derselben Bestellung zum dritten Mal ohne `fulfilment`
> an, loggt er eine Warnung mit allen registrierten Listenern von `PantebexOrderEvent`.
> `shortcut: Zähler nur im Speicher pro Server, nach Neustart beginnt er neu; persistent machen, falls Verstöße
> durchrutschen.`

- Das Event feuert **einmal pro Bestellung und Empfänger** mit allen Produkten, die dieser Empfänger noch nicht
  bekommen hat. Ein Produkt, das auf einem anderen Server schon ausgeliefert wurde, ist nicht mehr dabei.
- `fulfilment` darf für dasselbe Produkt mehrfach gerufen werden, auch von verschiedenen Plugins. Jeder Aufruf ist ein
  eigener Versuch.
- Die Skip-Setter gelten für die ganze Bestellung. `skip-default-action` aus deliver.yml gilt pro Produkt. Die
  default-actions laufen für ein Produkt nur, wenn keines von beiden sie ausschaltet.
- **Abgebrochen:** Es laufen keine Actions. Ein `CANCELLED_EVENT`-Versuch wird geschrieben (`product_id = 0`,
  `class_name` = Klasse des Listeners, der `setCancelled(true)` gesetzt hat), und die Bestellung bleibt in
  `pending_orders`, bis `check` sie das nächste Mal anfasst (§4).
- **Cancel und `fulfilment`:** Ausgewertet wird, nachdem alle Listener gelaufen sind. Hat irgendein Listener
  `fulfilment(...)` gerufen, gilt das Event als nicht abgebrochen, egal in welcher Reihenfolge. Bukkit ruft auch nach
  einem Cancel weitere Listener auf, sofern sie nicht `ignoreCancelled` setzen. Ein ignorierter Cancel wird mit der
  Klasse des Listeners als Warnung geloggt. Sonst würde der nächste Versuch das bereits Ausgelieferte erneut anbieten.
- **Ausgeliefert ist ein Produkt hier**, wenn ein Listener `fulfilment` dafür gerufen hat oder es einen Eintrag unter
  `products` in deliver.yml hat. `default-actions` allein zählen nicht, sonst wäre jedes Produkt überall auslieferbar.
  Für ein Produkt, das hier nicht ausgeliefert wird, laufen auch keine default-actions. Es bleibt offen für den
  nächsten Server.

---

## 7. Ablauf einer Auslieferung

Für eine `transaction_id` und einen Spieler `p`. Vom Laden bis zum Event läuft alles asynchron. `offen(p)` sind die
Produkte von `p` aus `raw`, für die `<p>:<product_id>` nicht in `delivered` steht.

1. `orders.load(tx)`. Fehlt das Dokument, oder ist `p` nicht in `recipients`, wird `tx` aus `pending_orders` entfernt
   und eine Warnung geloggt. Ist `status ≠ 1` oder `offen(p)` leer, wird `tx` ebenfalls entfernt (ohne Warnung).
2. **Claim**, atomar auf dem Order-Dokument:
   `atomic().require(status, eq(1L)).require(claimed, not(contains(p))).add(claimed, p).commit()`.
   - `false`: Entweder ist `status` inzwischen ≠ 1 (dann `tx` entfernen), oder die Auslieferung läuft gerade auf einem
     anderen Server. Dann bleibt `tx` stehen. Der Ablauf endet hier.
   - So läuft für `p` immer nur ein Server, auch wenn Join und `onChange` gleichzeitig feuern oder der Spieler gerade
     den Server wechselt.
3. Das Dokument neu laden und `offen(p)` neu bestimmen, denn zwischen 1 und 2 kann ein anderer Server fertig geworden
   sein. Ist es leer, den Claim freigeben und `tx` entfernen.
4. `PantebexOrderEvent` mit `offen(p)` feuern.
5. **Abgebrochen** (und kein `fulfilment` gerufen, §6): Einen `CANCELLED_EVENT`-Versuch schreiben und
   `orders.doc(tx).remove(claimed, p)`. `tx` bleibt in `pending_orders`. Ende.
6. Bestimmen, welche Produkte hier ausgeliefert werden (§6), und sofort auf dem Order-Dokument
   `add(delivered, "<p>:<id>")` für jedes davon, dann `remove(claimed, p)`. Das sind einfache Schreibzugriffe über
   `RemoteDoc`. Pantheon legt sie bei einem Agora-Ausfall in die Outbox ([agora.md §8](agora.md#lokale-outbox)),
   bedingte Operationen dagegen nicht. Der Claim ist damit freigegeben, **bevor** die Actions laufen. Wechselt der
   Spieler während eines `delay` den Server, kann der neue Server die dort auslieferbaren Produkte sofort übernehmen.
7. Für jedes `fulfilment(...)` einen `FULFILMENT`-Versuch schreiben.
8. Auf dem Main-Thread (`pantheon.mainThread()`) für jedes hier ausgelieferte Produkt:
   default-actions (wenn nicht übersprungen), dann product actions (wenn nicht übersprungen). `delay` plant den Rest
   mit dem Bukkit-Scheduler ein. Für Produkte mit deliver.yml-Eintrag wird ein `FULFILMENT`-Versuch mit
   `plugin = Pantebex` und `ctx {skippedActionCommon, skippedActionProduct}` geschrieben.
9. Ist `offen(p)` jetzt leer, `pantheon.players().data(p).remove(PENDING_ORDERS, tx)`. Das klappt auch, wenn der
   Spieler schon weg ist. Sonst bleibt `tx` stehen, und auf diesem Server steht eine Info-Zeile im Log
   (`<tx>: Produkt <id> wird auf <node> nicht ausgeliefert`). Der nächste Join, etwa auf dem passenden Server,
   versucht es erneut.

Auch in den Schritten 1 bis 3 wird `tx` über `players().data(p)` entfernt, nicht über den lokalen Spieler.

**Geht der Spieler während eines `delay`:** Die restlichen `console`-Commands laufen trotzdem. `self`, `chat` und
`title` entfallen und stehen als `{skippedOffline: "<anzahl>"}` im `ctx`. Das Produkt gilt als ausgeliefert.

**Garantie:** höchstens einmal pro Produkt. Der Claim hält nur von Schritt 2 bis Schritt 6, also über das Event.
Stürzt der Server in diesem Fenster ab, bleibt `p` in `claimed`, und die Bestellung wird nicht mehr automatisch
versucht. Sie zeigt sich als `claimed` mit `pending_orders`-Eintrag. Ein Admin entscheidet anhand der
`FULFILMENT`-Versuche: Claim entfernen (das Offene nochmal ausliefern) oder die Produkte in `delivered` eintragen.
Ein Absturz nach Schritt 6 verliert höchstens die noch nicht gelaufenen Actions, die Produkte gelten dann trotzdem
als ausgeliefert.
`shortcut: kein automatisches Freigeben hängender Claims, nachrüsten mit Zeitstempel im Claim, falls es in der Praxis
vorkommt.`

---

## 8. Fehlerfälle

| Fall                                      | Verhalten                                                                     |
|-------------------------------------------|-------------------------------------------------------------------------------|
| Agora im Dienst nicht erreichbar          | Tebex bekommt `200`, der Webhook wartet in der Inbox, der Worker holt ihn nach |
| Dienst komplett down                      | Tebex erreicht niemanden und stellt später erneut zu                          |
| Absturz zwischen Inbox-Commit und `200`   | Kommt der Webhook erneut, ist er ein Duplikat (`webhook_id`). Sonst ist er ohnehin schon in der Inbox |
| Inbox nicht schreibbar                    | `503` an Tebex, Fehler-Log, `/health` meldet `503`. Tebex stellt später erneut zu |
| Volume des Dienstes verloren              | Offene Einträge sind weg und kommen nicht wieder. Nicht abgedeckt, das Volume muss gesichert sein |
| Agora lehnt dauerhaft ab                  | Eintrag `dead`, Fehler-Log, Admin korrigiert und setzt zurück                 |
| Spieler offline                           | Eintrag wartet in `pending_orders`, Check beim nächsten Join                  |
| Agora auf dem Server weg                  | Der Claim scheitert, `tx` bleibt pending. Nach dem Reconnect gleicht Pantheon die Spielerdaten ab (`ReconnectSync`), und `onChange` feuert für alles, was sich in der Zwischenzeit geändert hat. Ein Spieler, der online bleibt, bekommt neue Bestellungen also trotzdem. Bestellungen, deren Claim scheiterte, kommen erst beim nächsten Join oder der nächsten Änderung dran |
| Refund vor Auslieferung                   | Dienst entfernt den Eintrag, Claim scheitert ohnehin an `status`              |
| Refund nach Auslieferung                  | Nur `status` wird gesetzt, kein Zurücknehmen (v1)                              |
| Produkt ohne Eintrag in deliver.yml und ohne `fulfilment` | Bleibt offen, Info im Log, nächster Versuch beim nächsten Join |
| Listener wirft eine Exception             | Bukkit loggt sie, der Ablauf geht weiter wie bei einem nicht abgebrochenen Event |

---

## 9. Betrachtete Ansätze

### Anbindung des Dienstes

| Ansatz                                  | Vorteil                                   | Nachteil                                               |
|-----------------------------------------|-------------------------------------------|--------------------------------------------------------|
| **`agora-client` direkt** (gewählt)     | Keine Änderung an Pantheon, wenig Code    | `FieldSpec` von Hand, keine Outbox                      |
| Headless Pantheon ohne Bukkit           | Typsichere Fields auch im Dienst          | Umbau von `api`/`core`, die an Paper-Typen hängen       |
| Webhook-Endpoint in Agora               | Kein eigener Dienst                       | Tebex-Logik im Kern-Dienst                              |

Der Aufwand für ein Headless Pantheon lohnt sich für drei Felder nicht.

### Versuche speichern

Möglich wäre auch eine Liste im Order-Dokument. Ein Record-Feld lässt sich aber nur als Ganzes setzen, und zwei
Schreiber würden sich überschreiben. Ein Dokument pro Versuch braucht keine Abstimmung.

### Claim vor oder nach dem Event

Ohne Claim vor dem Event könnten zwei Server bei einem Serverwechsel das Event gleichzeitig feuern, und Listener
anderer Plugins würden doppelt ausliefern. Deshalb wird vorher geclaimt, und ein Abbruch gibt den Claim wieder frei.

### Erledigt pro Bestellung oder pro Produkt

Pro Bestellung wäre einfacher, setzt aber gleiche Plugins und gleiche deliver.yml auf allen Servern voraus. Ein Kit,
das es nur auf Survival gibt, ginge sonst in der Lobby verloren. Deshalb wird pro Produkt abgerechnet (`delivered`),
gesperrt wird weiter pro Empfänger (`claimed`).

---

## 10. Entscheidungen und offene Fragen

### Festgelegt

Vom Auftraggeber:

- **Zwei Module**, Dienst und Paper-Plugin, außerhalb dieses Repos.
- **Anbindung über `agora-client`**, ohne gemeinsames Modul und ohne Headless Pantheon.
- **Refunds, Disputes und Abo-Ende in v1:** nur speichern und noch nicht Ausgeliefertes entfernen, nichts
  zurücknehmen.
- **Reihenfolge:** Event → default-actions → product actions. Ein Event pro Bestellung mit allen Produkten.
- **Event-API:** `fulfilment(plugin, productId, Map)` und `fulfilment(plugin, productId, comment)`,
  `setSkipConfiguredCommonActions`, `setSkipConfiguredProductActions`, abbrechbar.
- **Abgebrochen** heißt: Die Bestellung bleibt pending und bekommt einen `CANCELLED_EVENT`-Versuch mit `class_name`.
  Hat schon ein Listener `fulfilment` gerufen, wird der Abbruch ignoriert und geloggt. Ausgewertet wird nach allen
  Listenern, ein `fulfilment` gewinnt also immer, auch nach einem Cancel (unsere Lesart der Vorgabe).
- **Ein Produkt, das auf diesem Server niemand ausliefert, wartet** auf einen Server, der es kann. Die übrigen
  Produkte gehen sofort raus. Erledigt wird deshalb pro Produkt abgerechnet.
- **Agora weg, Tebex bekommt trotzdem `200`.** Der Dienst legt jeden geprüften Webhook in eine lokale SQLite-Inbox und
  antwortet erst dann `200`. Ein Worker überträgt die Inbox nach Agora.
- **Dienst selbst weg:** Pantebex verlässt sich darauf, dass Tebex den Webhook später erneut zustellt. Es gibt keinen
  Abgleich über die Tebex-API.
- **Vertrag für Plugins:** Wer im Event ausliefert, muss `fulfilment` aufrufen. `pending_orders` ist intern, kein
  Plugin hört darauf (§6).
- **`delivery_attempts`** als eigener Store, ein Dokument pro Versuch, mit `product_id`. `ctx` ist eine
  `Map<String, String>`.
- **Name des Stores** `pantebex:orders`.

Vorschläge in diesem Dokument (korrigierbar):

- Name **Pantebex**, Module `pantebex-service` und `pantebex-paper`.
- `raw` statt einzeln kodierter Produkte im Order-Dokument. Das Plugin parst mit Gson.
- `claimed` (pro Empfänger) als Sperre und `delivered` (pro Empfänger und Produkt) als Erledigt-Marker im
  Order-Dokument, Garantie höchstens einmal pro Produkt. Ein hängender Claim nach einem Absturz wird von Hand gelöst.
- „Hier auslieferbar“ heißt: `fulfilment` gerufen oder Eintrag unter `products`. `default-actions` allein zählen nicht.
- Refund-Typen: `dispute.won` trägt nicht Ausgelieferte wieder ein, `recurring-payment.ended` entfernt nur den Eintrag
  der letzten Zahlung.
- Zeilen desselben Produkts werden zusammengefasst.
- Ein wartendes Produkt erzeugt keinen Versuch, nur eine Info-Zeile im Log, damit Lobby-Joins den Store nicht füllen.
- Actions laufen einmal pro Produkt, `{quantity}` als Platzhalter.
- `variables` und `custom` landen in v1 nicht in Commands.
- Geht der Spieler während eines `delay`, laufen Konsolen-Commands weiter.
- `chat` und `title` nutzen MiniMessage mit den Theme-Tags des Nodes.
- JDK `HttpServer` statt eines Web-Frameworks.
- Inbox statt Outbox: gespeichert wird der rohe Webhook, nicht einzelne Agora-Operationen. Live-Pfad und Nachholen
  nutzen denselben Verarbeitungsweg.
- Reihenfolge pro `transaction_id`, `payment.completed` zuerst, ein Worker-Thread, genau eine Instanz.
- Backoff bis 5 min ohne Limit bei transienten Fehlern. Ein Refund vor seiner Bestellung wartet höchstens 7 Tage,
  `done` wird nach 30 Tagen gelöscht.
- Warnung nach dem dritten Event ohne `fulfilment` für dasselbe Produkt, gezählt pro Server im Speicher.

### Offen, vor dem Bau zu prüfen

- **Format von `username.id`:** Die Tebex-Doku zeigt `"1234"`. Für Minecraft-Stores sollte das die UUID ohne
  Bindestriche sein. Vor dem Bau einen Test-Webhook aus dem echten Store ansehen.
- **Daten-Aufrufe ohne Stream:** Aus dem Agora-Code gelesen, noch nicht ausgeführt. Ein Smoke-Test `Create` + `Apply`
  mit einem nie gestarteten `AgoraConnection` bestätigt es.
- **Abo-Verlängerungen:** Ob Tebex bei `recurring-payment.renewed` zusätzlich ein `payment.completed` schickt, sagt
  die Doku nicht. v1 liefert nur bei `payment.completed` aus.
- **Rechte:** Agora kennt keine Rechte pro Namespace ([agora.md §9](agora.md#9-verbindungen-und-sicherheit)). Der Token
  des Dienstes darf also alles. Fällt er in fremde Hände, kann man damit beliebige Daten schreiben.

### Bewusst nicht in v1

Zurücknehmen bei Refund, Commands zur Ansicht der Versuche (`/pantebex attempts …`), Audit-Log-Einträge, Tebex-Login-
Webhooks.
