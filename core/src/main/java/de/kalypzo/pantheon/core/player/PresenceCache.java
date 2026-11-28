package de.kalypzo.pantheon.core.player;

import de.kalypzo.pantheon.core.backend.PresenceBackend;
import de.kalypzo.pantheon.core.backend.PresenceChange;
import de.kalypzo.pantheon.core.backend.PresenceEntry;
import de.kalypzo.pantheon.data.Subscription;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Node-local copy of the network presence (player.md §3, §5). Fed by the backend snapshot and presence events.
 * Reads are safe from any thread and never block; writes are serialized. A {@code Replaced} (Welcome, or restore after
 * an outage) swaps the whole content; until one arrives the old copy stays valid (E11).
 */
public final class PresenceCache {

    /** Entries plus lower-cased name index. Upsert/Removed change the maps in place; Replaced swaps in a new State. */
    private record State(Map<UUID, PresenceEntry> entries, Map<String, UUID> names) {
        static State of(Collection<PresenceEntry> all) {
            State st = new State(new ConcurrentHashMap<>(), new ConcurrentHashMap<>());
            for (PresenceEntry p : all) st.put(p);
            return st;
        }

        /** Entry first, then the name: a reader never finds a name without its entry. */
        void put(PresenceEntry p) {
            PresenceEntry old = entries.put(p.player(), p);
            names.put(key(p.name()), p.player());
            if (old != null && !key(old.name()).equals(key(p.name()))) names.remove(key(old.name()), p.player());
        }

        void remove(UUID player) {
            PresenceEntry old = entries.remove(player);
            // shortcut: duplicate names are not re-indexed on leave, names are unique per network; rebuild the index here if that ever changes
            if (old != null) names.remove(key(old.name()), player);
        }
    }

    private volatile State state = State.of(List.of());
    private final Object writeLock = new Object();

    public PresenceCache(PresenceBackend backend) {
        Subscription sub = backend.onPresenceChanged(this::apply);
        try {
            synchronized (writeLock) {
                state = State.of(backend.snapshot());
            }
        } catch (RuntimeException | Error e) {
            sub.unsubscribe();
            throw e;
        }
    }

    public Optional<PresenceEntry> get(UUID player) {
        return Optional.ofNullable(state.entries().get(player));
    }

    public Optional<PresenceEntry> byName(String name) {
        State st = state;
        UUID id = st.names().get(key(name));
        return id == null ? Optional.empty() : Optional.ofNullable(st.entries().get(id));
    }

    public Collection<PresenceEntry> all() {
        return Collections.unmodifiableCollection(state.entries().values());
    }

    /** Writes are serialized; readers never block and may see a change half applied for a moment. */
    private void apply(PresenceChange change) {
        synchronized (writeLock) {
            switch (change) {
                case PresenceChange.Replaced r -> state = State.of(r.all());
                case PresenceChange.Upsert u -> state.put(u.e());
                case PresenceChange.Removed r -> state.remove(r.player());
            }
        }
    }

    private static String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }
}
