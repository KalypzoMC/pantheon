package de.kalypzo.pantheon.core.player;

import static org.assertj.core.api.Assertions.assertThat;

import de.kalypzo.pantheon.core.backend.PresenceChange;
import de.kalypzo.pantheon.core.backend.PresenceEntry;
import de.kalypzo.pantheon.core.backend.memory.InMemoryNetwork;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.HashMap;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;

/** Joins, switches and quits out of the presence changes Agora really sends (player.md §3). */
class VisitTrackerTest {

    private static final UUID ID = UUID.randomUUID();
    private static final long FIRST = 1_000;
    private static final long SECOND = 2_000;
    /** An entry a proxy restored: Agora does not know the session start. */
    private static final long RESTORED = 0;

    private final List<String> moves = new ArrayList<>();
    private final VisitTracker tracker = new VisitTracker(m -> moves.add(m.from() + ">" + m.to()));
    private final Map<UUID, PresenceEntry> presence = new HashMap<>();

    @Test
    void joinSwitchQuit() {
        upsert(FIRST, null);
        assertThat(moves).isEmpty(); // the proxy login alone is no join
        upsert(FIRST, "lobby");
        upsert(FIRST, "farm");
        upsert(FIRST, "farm"); // name or locale only
        removed();
        assertThat(moves).containsExactly("null>lobby", "lobby>farm", "farm>null");
    }

    @Test
    void quitBeforeTheFirstServerIsSilent() {
        upsert(FIRST, null);
        removed();
        assertThat(moves).isEmpty();
    }

    @Test
    void newLoginWithoutRemovedEndsTheOldVisit() {
        login(FIRST, "farm");
        upsert(SECOND, null);
        assertThat(moves).containsExactly("null>farm", "farm>null");
        upsert(SECOND, "lobby");
        assertThat(moves).containsExactly("null>farm", "farm>null", "null>lobby");
    }

    @Test
    void emptyServerDuringASwitchIsNoQuit() {
        login(FIRST, "farm");
        upsert(FIRST, null);
        upsert(FIRST, "lobby");
        assertThat(moves).containsExactly("null>farm", "farm>lobby");
    }

    @Test
    void playersOfALostProxyQuitAndJoinAgain() {
        login(FIRST, "farm");
        removed();
        upsert(RESTORED, "farm"); // its Hello
        removed();
        assertThat(moves).containsExactly("null>farm", "farm>null", "null>farm", "farm>null");
    }

    @Test
    void changeBeforeTheFirstWelcomeIsNoJoin() {
        upsert(FIRST, "farm"); // already online, the snapshot is not here yet
        assertThat(moves).isEmpty();
        removed();
        assertThat(moves).containsExactly("farm>null");
    }

    @Test
    void agoraRestartIsSilentAndKeepsTheVisit() {
        login(FIRST, "farm");
        moves.clear();
        replaced(); // the proxy is not back yet
        upsert(RESTORED, "farm");
        assertThat(moves).isEmpty();
        upsert(RESTORED, "lobby");
        removed();
        assertThat(moves).containsExactly("farm>lobby", "lobby>null");
    }

    @Test
    void replacedReportsNothing() {
        login(FIRST, "farm");
        moves.clear();
        replaced(entry(SECOND, "lobby"), new PresenceEntry(UUID.randomUUID(), "Bob", "lobby", "p", Locale.GERMANY,
                Instant.ofEpochMilli(FIRST)));
        assertThat(moves).isEmpty();
        upsert(SECOND, "farm");
        assertThat(moves).containsExactly("lobby>farm");
    }

    @Test
    void replacedKeepsTheServerDuringAGap() {
        login(FIRST, "farm");
        moves.clear();
        replaced(entry(FIRST, null));
        upsert(FIRST, "lobby");
        assertThat(moves).containsExactly("farm>lobby");
    }

    @Test
    void loginRunningDuringReplacedStillJoins() {
        replaced(entry(FIRST, null));
        upsert(FIRST, "lobby");
        assertThat(moves).containsExactly("null>lobby");
    }

    @Test
    void presenceCacheReportsWithTheNewStateVisible() {
        try (InMemoryNetwork net = new InMemoryNetwork()) {
            PresenceCache cache = new PresenceCache(net.node("lobby"));
            List<NetworkMove> seen = new CopyOnWriteArrayList<>();
            List<Boolean> online = new CopyOnWriteArrayList<>();
            cache.onMove(m -> {
                online.add(cache.get(ID).isPresent());
                seen.add(m);
            });
            net.join(entry(FIRST, null));
            net.switchServer(ID, "lobby");
            net.leave(ID);
            Awaitility.await().untilAsserted(() -> assertThat(seen).containsExactly(
                    new NetworkMove(ID, "Alice", null, "lobby"), new NetworkMove(ID, "Alice", "lobby", null)));
            assertThat(online).containsExactly(true, false);
        }
    }

    private void login(long since, String server) {
        upsert(since, null);
        upsert(since, server);
    }

    private void upsert(long since, String server) {
        PresenceEntry e = entry(since, server);
        tracker.upsert(presence.put(ID, e), e);
    }

    private void removed() {
        presence.remove(ID);
        tracker.remove(ID);
    }

    private void replaced(PresenceEntry... all) {
        presence.clear();
        for (PresenceEntry e : all) presence.put(e.player(), e);
        tracker.replace(new PresenceChange.Replaced(List.of(all)).all());
    }

    private static PresenceEntry entry(long since, String server) {
        return new PresenceEntry(ID, "Alice", server, "proxy-1", Locale.GERMANY, Instant.ofEpochMilli(since));
    }
}
