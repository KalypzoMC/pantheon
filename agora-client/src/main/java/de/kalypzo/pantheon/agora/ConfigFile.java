package de.kalypzo.pantheon.agora;

import de.bsommerfeld.jshepherd.annotation.Comment;
import de.bsommerfeld.jshepherd.annotation.Key;
import de.bsommerfeld.jshepherd.core.ConfigurablePojo;
import de.bsommerfeld.jshepherd.core.ConfigurationException;
import de.bsommerfeld.jshepherd.core.ConfigurationLoader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * The second configuration source besides the environment, the same on Paper and Velocity: {@code config.yml} in the
 * plugin's data folder. As soon as one {@code PANTHEON_*} environment variable is set, only the environment counts and
 * the file is not even read. Otherwise the file is loaded (created with commented defaults if missing) and handed on
 * under the variable names, so everything after this reads one map. Messages never contain a value.
 */
public final class ConfigFile {

    public static final String NAME = "config.yml";
    static final String ENV_PREFIX = "PANTHEON_";

    private ConfigFile() {}

    /** True if one {@code PANTHEON_*} variable has a value: then the file is ignored. */
    public static boolean usesEnvironment(Map<String, String> env) {
        return env.entrySet().stream()
                .anyMatch(e -> e.getKey().startsWith(ENV_PREFIX) && e.getValue() != null && !e.getValue().isBlank());
    }

    /** The environment if it configures Pantheon, else the values of {@code <dataFolder>/config.yml}. */
    public static Map<String, String> resolve(Map<String, String> env, Path dataFolder) throws NodeConfigException {
        if (usesEnvironment(env)) return env;
        Path file = dataFolder.resolve(NAME);
        Settings s = load(file);
        Map<String, String> values = new HashMap<>();
        values.put(NodeConfig.ENV_ADDRESS, s.address);
        values.put(NodeConfig.ENV_NODE_ID, s.nodeId);
        values.put(NodeConfig.ENV_TOKEN, s.token);
        values.put("PANTHEON_BACKEND", s.backend);
        values.put("PANTHEON_LOGIN_TIMEOUT_MS", String.valueOf(s.loginTimeoutMs));
        values.values().removeIf(v -> v == null); // a key left empty in YAML is null
        return Map.copyOf(values);
    }

    private static Settings load(Path file) throws NodeConfigException {
        Path backup = file.resolveSibling(file.getFileName() + ".bak");
        FileTime backupBefore = modified(backup);
        // jshepherd finds its YAML support with ServiceLoader on the context class loader, which on Paper and
        // Velocity is not the plugin's: point it at ours while the registry initializes
        Thread thread = Thread.currentThread();
        ClassLoader previous = thread.getContextClassLoader();
        thread.setContextClassLoader(ConfigFile.class.getClassLoader());
        Settings s;
        try {
            s = ConfigurationLoader.from(file).withComments().load(Settings::new);
        } catch (ConfigurationException e) {
            throw new NodeConfigException("Cannot read " + file + ": " + e.getMessage());
        } finally {
            thread.setContextClassLoader(previous);
        }
        // on a file it cannot parse, jshepherd backs it up and goes on with the defaults: refuse to start on those
        if (!Objects.equals(backupBefore, modified(backup))) {
            throw new NodeConfigException(file + " is not valid (YAML syntax or a wrong type, e.g. text in "
                    + "login-timeout-ms). A copy of it is in " + backup + ", fix it and put it back as " + NAME);
        }
        return s;
    }

    private static @Nullable FileTime modified(Path path) {
        try {
            return Files.getLastModifiedTime(path);
        } catch (IOException e) {
            return null; // missing
        }
    }

    @Comment({"Pantheon configuration, the same on Paper and Velocity.",
            "Ignored completely as soon as one PANTHEON_* environment variable is set (docs/pantheon.md)."})
    static final class Settings extends ConfigurablePojo<Settings> {

        @Key("agora-address")
        @Comment("Address of Agora, e.g. agora:9090 (PANTHEON_AGORA_ADDRESS)")
        String address = "";

        @Key("node-id")
        @Comment("Unique node name, equal to the server name in the proxy's server list (PANTHEON_NODE_ID)")
        String nodeId = "";

        @Key("agora-token")
        @Comment("Token of this node, a line node-id=token in Agora's AGORA_TOKENS_FILE (PANTHEON_AGORA_TOKEN)")
        String token = "";

        @Key("backend")
        @Comment("Paper only: agora, or memory for tests and local development (PANTHEON_BACKEND)")
        String backend = "agora";

        @Key("login-timeout-ms")
        @Comment("Paper only: timeout for loading and login in milliseconds (PANTHEON_LOGIN_TIMEOUT_MS)")
        long loginTimeoutMs = 5000;
    }
}
