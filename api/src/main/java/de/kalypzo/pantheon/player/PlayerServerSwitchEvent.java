package de.kalypzo.pantheon.player;

import java.util.UUID;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.jetbrains.annotations.NotNull;

/**
 * A player who is already in the network moved from one server to another. Fired on the main thread.
 *
 * <p><b>Fires on every server</b>, and is not repeated after an outage, see {@link PlayerNetworkJoinEvent}.
 */
public final class PlayerServerSwitchEvent extends Event {

    private static final HandlerList HANDLERS = new HandlerList();

    private final UUID uniqueId;
    private final String name;
    private final String from;
    private final String to;

    public PlayerServerSwitchEvent(UUID uniqueId, String name, String from, String to) {
        this.uniqueId = uniqueId;
        this.name = name;
        this.from = from;
        this.to = to;
    }

    public UUID uniqueId() {
        return uniqueId;
    }

    public String name() {
        return name;
    }

    public String from() {
        return from;
    }

    public String to() {
        return to;
    }

    @Override
    public @NotNull HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
