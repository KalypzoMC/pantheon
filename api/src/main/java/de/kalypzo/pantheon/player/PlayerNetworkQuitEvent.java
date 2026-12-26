package de.kalypzo.pantheon.player;

import java.util.UUID;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.jetbrains.annotations.NotNull;

/**
 * A player left the network. Not fired for a server switch, nor for a player who left before reaching their first
 * server. Fired on the main thread.
 *
 * <p><b>Fires on every server</b>, and is not repeated after an outage, see {@link PlayerNetworkJoinEvent}.
 *
 * <p>If a proxy loses its connection to Agora, its players count as gone although they may still be playing. When they
 * are back, a {@link PlayerNetworkJoinEvent} follows.
 */
public final class PlayerNetworkQuitEvent extends Event {

    private static final HandlerList HANDLERS = new HandlerList();

    private final UUID uniqueId;
    private final String name;
    private final String server;

    public PlayerNetworkQuitEvent(UUID uniqueId, String name, String server) {
        this.uniqueId = uniqueId;
        this.name = name;
        this.server = server;
    }

    public UUID uniqueId() {
        return uniqueId;
    }

    public String name() {
        return name;
    }

    /** The last server. */
    public String server() {
        return server;
    }

    @Override
    public @NotNull HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
