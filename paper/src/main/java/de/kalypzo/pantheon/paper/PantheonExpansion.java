package de.kalypzo.pantheon.paper;

import de.kalypzo.pantheon.Pantheon;
import de.kalypzo.pantheon.data.DataNamespace;
import de.kalypzo.pantheon.data.Field;
import de.kalypzo.pantheon.player.ExpectedOnlinePlayerException;
import de.kalypzo.pantheon.player.LocalPanPlayer;
import de.kalypzo.pantheon.player.PanPlayer;
import java.util.Collection;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import me.clip.placeholderapi.PlaceholderAPIPlugin;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;

/**
 * PlaceholderAPI expansion {@code pantheon}: {@code <namespace>.<field>} of a player on this server, {@code server}
 * and {@code lang} from the presence, {@code online} and {@code online_<server>} for the network. Names come from
 * untrusted text (chat), so lookups never create a namespace or field. Thread-safe: PAPI may call off the main thread.
 */
final class PantheonExpansion extends PlaceholderExpansion {

    private static final String ONLINE_PREFIX = "online_";

    private final Pantheon pantheon;
    private final String version;
    private final Function<Boolean, String> bools;

    PantheonExpansion(Pantheon pantheon, String version) {
        this(pantheon, version, b -> b ? PlaceholderAPIPlugin.booleanTrue() : PlaceholderAPIPlugin.booleanFalse());
    }

    /** {@code bools} renders booleans; read per call so a PAPI config reload applies. */
    PantheonExpansion(Pantheon pantheon, String version, Function<Boolean, String> bools) {
        this.pantheon = pantheon;
        this.version = version;
        this.bools = bools;
    }

    @Override
    public String getIdentifier() {
        return "pantheon";
    }

    @Override
    public String getAuthor() {
        return "Kalypzo";
    }

    @Override
    public String getVersion() {
        return version;
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public @Nullable String onRequest(@Nullable OfflinePlayer player, String params) {
        if (params.equals("online")) {
            return String.valueOf(pantheon.players().online().size());
        }
        if (params.startsWith(ONLINE_PREFIX)) {
            String server = params.substring(ONLINE_PREFIX.length());
            return String.valueOf(pantheon.players().online().stream()
                    .filter(p -> p.server().filter(server::equals).isPresent()).count());
        }
        if (player == null) {
            return null;
        }
        return switch (params) {
            case "server" -> presence(player).flatMap(PanPlayer::server).orElse(null);
            case "lang" -> presence(player).map(p -> p.lang().toLanguageTag()).orElse(null);
            default -> field(player, params);
        };
    }

    private Optional<PanPlayer> presence(OfflinePlayer player) {
        return pantheon.players().online(player.getUniqueId());
    }

    private @Nullable String field(OfflinePlayer offline, String params) {
        int dot = params.indexOf('.');
        if (dot <= 0 || dot == params.length() - 1 || params.indexOf('.', dot + 1) >= 0) {
            return null;
        }
        Optional<Field<?>> field = DataNamespace.find(params.substring(0, dot))
                .flatMap(ns -> ns.field(params.substring(dot + 1)));
        Player player = offline.getPlayer();
        if (field.isEmpty() || player == null) {
            return null;
        }
        LocalPanPlayer local = pantheon.getPlayer(player);
        if (!local.isLocal()) {
            return null; // profile data only lives on the player's server
        }
        Object value;
        try {
            value = local.data().get(field.get());
        } catch (ExpectedOnlinePlayerException e) {
            return null; // left between the check and the read
        }
        return render(value);
    }

    private String render(@Nullable Object value) {
        if (value == null) {
            return ""; // known field without value: show nothing instead of the raw placeholder
        }
        if (value instanceof Boolean b) {
            return bools.apply(b);
        }
        if (value instanceof Collection<?> c) {
            return c.stream().map(String::valueOf).collect(Collectors.joining(", "));
        }
        return String.valueOf(value);
    }
}
