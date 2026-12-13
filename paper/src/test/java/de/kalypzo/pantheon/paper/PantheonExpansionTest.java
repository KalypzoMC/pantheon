package de.kalypzo.pantheon.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import de.kalypzo.pantheon.Pantheon;
import de.kalypzo.pantheon.core.backend.PresenceEntry;
import de.kalypzo.pantheon.core.backend.memory.InMemoryNetwork;
import de.kalypzo.pantheon.data.DataNamespace;
import de.kalypzo.pantheon.data.Field;
import de.kalypzo.pantheon.spi.PantheonProvider;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

/** The PlaceholderAPI expansion (spec 2026-12-13-placeholder-expansion-design). */
class PantheonExpansionTest {

    private static final DataNamespace NS = DataNamespace.of("papi_test");
    private static final Field<Long> COINS = NS.ofLong("coins", 0L);
    private static final Field<Boolean> VIP = NS.ofBoolean("vip", false);
    private static final Field<Set<String>> KITS = NS.ofSet("kits", String.class);
    private static final Field<Instant> SEEN = NS.ofInstant("seen");

    private ServerMock server;
    private PantheonPlugin pantheonPlugin;
    private Pantheon pantheon;
    private PantheonExpansion expansion;

    @BeforeEach
    void setUp() {
        server = MockBukkit.mock();
        PantheonPlugin.environment = () -> Map.of("PANTHEON_BACKEND", "memory", "PANTHEON_NODE_ID", "lobby-1");
        pantheonPlugin = MockBukkit.load(PantheonPlugin.class);
        pantheon = Pantheon.get(MockBukkit.createMockPlugin("Other"));
        expansion = new PantheonExpansion(pantheon, pantheonPlugin.runtime(), "1.0", b -> b ? "yes" : "no");
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
        PantheonPlugin.environment = System::getenv;
        PantheonProvider.unregister();
    }

    private InMemoryNetwork network() {
        return pantheonPlugin.runtime().started().network().orElseThrow();
    }

    private UUID joinRemote() {
        UUID remote = UUID.randomUUID();
        network().join(new PresenceEntry(remote, "Alex", "lobby-2", "proxy-1", Locale.US, Instant.EPOCH));
        await().until(() -> pantheonPlugin.runtime().started().presence().get(remote).isPresent()); // delivered async
        return remote;
    }

    @Test
    void readsFieldsOfLocalPlayer() {
        PlayerMock player = server.addPlayer("Notch");
        var data = pantheon.getPlayer(player).data();
        data.inc(COINS, 1250L);
        data.set(VIP, true);
        data.add(KITS, "a");
        data.add(KITS, "b");
        assertThat(expansion.onRequest(player, "papi_test.coins")).isEqualTo("1250");
        assertThat(expansion.onRequest(player, "papi_test.vip")).isEqualTo("yes");
        assertThat(expansion.onRequest(player, "papi_test.kits").split(", ")).containsExactlyInAnyOrder("a", "b");
    }

    @Test
    void knownFieldWithoutValueIsEmpty() {
        PlayerMock player = server.addPlayer("Notch");
        assertThat(expansion.onRequest(player, "papi_test.seen")).isEmpty();
    }

    @Test
    void unknownNamesResolveToNullAndCreateNothing() {
        PlayerMock player = server.addPlayer("Notch");
        assertThat(expansion.onRequest(player, "ghost.coins")).isNull();
        assertThat(expansion.onRequest(player, "papi_test.gems")).isNull();
        assertThat(DataNamespace.find("ghost")).isEmpty();
        assertThat(NS.field("gems")).isEmpty();
    }

    @Test
    void malformedParamsResolveToNull() {
        PlayerMock player = server.addPlayer("Notch");
        for (String params : new String[] {"", "papi_test.", ".coins", "a.b.c", "PAPI_TEST.coins", "unknown"}) {
            assertThat(expansion.onRequest(player, params)).as(params).isNull();
        }
    }

    @Test
    void playerWithoutSessionResolvesToNull() {
        PlayerMock stranger = new PlayerMock(server, "Stranger", UUID.randomUUID());
        assertThat(expansion.onRequest(stranger, "papi_test.coins")).isNull();
    }

    @Test
    void remotePlayerHasPresenceButNoFields() {
        var remote = server.getOfflinePlayer(joinRemote());
        assertThat(expansion.onRequest(remote, "server")).isEqualTo("lobby-2");
        assertThat(expansion.onRequest(remote, "lang")).isEqualTo("en-US"); // the player's, not Pantheon's default de-DE
        assertThat(expansion.onRequest(remote, "papi_test.coins")).isNull();
    }

    @Test
    void serverAndLangOfLocalPlayer() {
        PlayerMock player = server.addPlayer("Notch");
        assertThat(expansion.onRequest(player, "server")).isEqualTo("lobby-1");
        assertThat(expansion.onRequest(player, "lang")).isNotNull();
    }

    @Test
    void onlineCounts() {
        server.addPlayer("Notch");
        joinRemote();
        assertThat(expansion.onRequest(null, "online")).isEqualTo("2");
        assertThat(expansion.onRequest(null, "online_lobby-2")).isEqualTo("1");
        assertThat(expansion.onRequest(null, "online_nowhere")).isEqualTo("0");
        assertThat(expansion.onRequest(null, "online_lobby-1")).isEqualTo("1"); // local, maybe without presence
    }

    @Test
    void nullPlayerOnlyNetworkPlaceholders() {
        assertThat(expansion.onRequest(null, "papi_test.coins")).isNull();
        assertThat(expansion.onRequest(null, "server")).isNull();
    }

    @Test
    void metadata() {
        assertThat(expansion.getIdentifier()).isEqualTo("pantheon");
        assertThat(expansion.persist()).isTrue();
        assertThat(expansion.getRequiredPlugin()).isEqualTo(pantheonPlugin.getName()); // PAPI unregisters on disable
    }

    @Test
    void namespaceStartingWithOnlineIsAField() {
        Field<Long> claimed = DataNamespace.of("online_rewards").ofLong("claimed", 0L);
        PlayerMock player = server.addPlayer("Notch");
        pantheon.getPlayer(player).data().inc(claimed, 7L);
        assertThat(expansion.onRequest(player, "online_rewards.claimed")).isEqualTo("7");
        assertThat(expansion.onRequest(null, "online_")).isNull();
    }
}
