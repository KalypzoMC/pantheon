package de.kalypzo.pantheon.core.player;

import de.kalypzo.pantheon.core.backend.PresenceEntry;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;

/**
 * Turns presence changes into joins, switches and quits (player.md §3). A visit starts with the first server, not with
 * the proxy login. The presence alone cannot tell them apart: a heartbeat may empty the server for a moment, and an
 * entry restored by a proxy has no session start (0). Not thread safe, {@link PresenceCache} calls it under its lock.
 */
final class VisitTracker {

    private record Visit(String name, Instant since, String server) {
        boolean endedBy(PresenceEntry e) {
            return known(e) && !e.onlineSince().equals(since);
        }
    }

    private final Map<UUID, Visit> visits = new HashMap<>();
    /** Reported as gone. If one is back without a login we saw (proxy reconnect), that is a join again. */
    private final Set<UUID> gone = new HashSet<>();
    private final Consumer<NetworkMove> moves;

    VisitTracker(Consumer<NetworkMove> moves) {
        this.moves = moves;
    }

    /** Takes over the whole presence without reporting anything: after an outage a diff would invent mass quits. */
    void replace(Collection<PresenceEntry> all) {
        Map<UUID, Visit> before = Map.copyOf(visits);
        visits.clear();
        gone.clear();
        for (PresenceEntry e : all) {
            Visit old = before.get(e.player());
            if (old != null && old.endedBy(e)) old = null;
            if (e.server() != null) {
                visits.put(e.player(), visit(old, e, e.server()));
            } else if (old != null) {
                visits.put(e.player(), old);
            }
        }
    }

    /** @param before the presence entry this one replaces */
    void upsert(@Nullable PresenceEntry before, PresenceEntry e) {
        UUID id = e.player();
        Visit old = visits.get(id);
        if (old != null && old.endedBy(e)) { // login again without a Removed in between
            remove(id);
            old = null;
        }
        String server = e.server();
        if (server == null) return; // logging in, or a gap during a switch
        visits.put(id, visit(old, e, server));
        if (old != null) {
            if (!old.server().equals(server)) moves.accept(new NetworkMove(id, e.name(), old.server(), server));
        } else if (gone.remove(id) || (before != null && before.server() == null)) {
            moves.accept(new NetworkMove(id, e.name(), null, server));
        } // else: was online before we knew them (first Welcome not here yet, or restored after an outage)
    }

    void remove(UUID id) {
        Visit ended = visits.remove(id);
        if (ended == null) return; // never reached a server
        gone.add(id);
        moves.accept(new NetworkMove(id, ended.name(), ended.server(), null));
    }

    private static Visit visit(@Nullable Visit old, PresenceEntry e, String server) {
        return new Visit(e.name(), old != null && !known(e) ? old.since() : e.onlineSince(), server);
    }

    private static boolean known(PresenceEntry e) {
        return e.onlineSince().toEpochMilli() > 0;
    }
}
