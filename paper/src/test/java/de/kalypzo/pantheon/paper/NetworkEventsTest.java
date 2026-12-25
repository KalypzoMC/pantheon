package de.kalypzo.pantheon.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import de.kalypzo.pantheon.core.backend.memory.InMemoryNetwork;
import de.kalypzo.pantheon.player.PlayerNetworkJoinEvent;
import de.kalypzo.pantheon.player.PlayerNetworkQuitEvent;
import de.kalypzo.pantheon.player.PlayerServerSwitchEvent;
import de.kalypzo.pantheon.spi.PantheonProvider;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

/** The Bukkit events for joins, switches and quits in the network, in memory mode. */
class NetworkEventsTest {

    private final List<String> seen = new CopyOnWriteArrayList<>();
    private ServerMock server;
    private PantheonPlugin pantheon;

    @BeforeEach
    void setUp() {
        server = MockBukkit.mock();
        PantheonPlugin.environment = () -> Map.of("PANTHEON_BACKEND", "memory", "PANTHEON_NODE_ID", "lobby-1");
        pantheon = MockBukkit.load(PantheonPlugin.class);
        server.getPluginManager().registerEvents(new Listener() {
            @EventHandler
            public void onJoin(PlayerNetworkJoinEvent e) {
                see("join " + e.name() + " " + e.server());
            }

            @EventHandler
            public void onSwitch(PlayerServerSwitchEvent e) {
                see("switch " + e.name() + " " + e.from() + " " + e.to());
            }

            @EventHandler
            public void onQuit(PlayerNetworkQuitEvent e) {
                see("quit " + e.name() + " " + e.server());
            }
        }, MockBukkit.createMockPlugin("Other"));
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
        PantheonPlugin.environment = System::getenv;
        PantheonProvider.unregister();
    }

    @Test
    void firesOnTheMainThreadInOrder() {
        InMemoryNetwork network = pantheon.runtime().started().network().orElseThrow();
        PlayerMock player = server.addPlayer("Notch");
        expect("join Notch lobby-1");
        network.switchServer(player.getUniqueId(), "farm-1");
        network.leave(player.getUniqueId());
        expect("join Notch lobby-1", "switch Notch lobby-1 farm-1", "quit Notch farm-1");
    }

    private void see(String event) {
        seen.add(server.isPrimaryThread() ? event : event + " off the main thread");
    }

    private void expect(String... events) {
        await().pollInSameThread().untilAsserted(() -> {
            server.getScheduler().performOneTick();
            assertThat(seen).containsExactly(events);
        });
    }
}
