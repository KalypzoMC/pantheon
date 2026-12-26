package de.kalypzo.pantheon.player;

import java.util.UUID;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.jetbrains.annotations.NotNull;

/**
 * A player joined the network and reached their first server. Switching servers later fires
 * {@link PlayerServerSwitchEvent} instead. Fired on the main thread.
 *
 * <p><b>Fires on every server</b>, not only on the player's: right for showing something to the players here, wrong for
 * something that may happen once in the network, such as a reward or a Discord message.
 *
 * <p>The client may still be loading the world, and there is no fixed order to Bukkit's {@code PlayerJoinEvent}.
 *
 * <p>What happens while this server has no connection to Agora is not reported afterwards, so a join or a quit can be
 * missing. Do not keep your own list of online players from these events, ask {@link PlayerService#online()}.
 */
public final class PlayerNetworkJoinEvent extends Event {

    private static final HandlerList HANDLERS = new HandlerList();

    private final UUID uniqueId;
    private final String name;
    private final String server;

    public PlayerNetworkJoinEvent(UUID uniqueId, String name, String server) {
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

    /** The first server. */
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
