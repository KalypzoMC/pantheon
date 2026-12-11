package de.kalypzo.pantheon.agora;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ConfigFileTest {

    @TempDir
    Path dir;

    @Test
    void environmentWinsAndTheFileIsNotTouched() throws Exception {
        Files.writeString(dir.resolve("config.yml"), "node-id: from-file\n");
        Map<String, String> env = Map.of("PANTHEON_NODE_ID", "from-env", "HOME", "/root");

        assertThat(ConfigFile.resolve(env, dir)).isSameAs(env);
    }

    @Test
    void blankOrForeignVariablesDoNotCountAsEnvironment() {
        assertThat(ConfigFile.usesEnvironment(Map.of("PANTHEON_NODE_ID", " ", "HOME", "/root"))).isFalse();
    }

    @Test
    void missingFileIsCreatedWithCommentedDefaultsAndIsIncomplete() throws Exception {
        Map<String, String> values = ConfigFile.resolve(Map.of(), dir);

        String yaml = Files.readString(dir.resolve("config.yml"));
        assertThat(yaml).contains("agora-address", "node-id", "agora-token", "# ");
        assertThat(values).containsEntry("PANTHEON_BACKEND", "agora")
                .containsEntry("PANTHEON_LOGIN_TIMEOUT_MS", "5000");
        assertThatThrownBy(() -> NodeConfig.fromEnv(values)).isInstanceOf(NodeConfigException.class)
                .hasMessageContaining("PANTHEON_AGORA_ADDRESS").hasMessageContaining("config.yml");
    }

    @Test
    void fileValuesBecomeTheNodeConfig() throws Exception {
        Files.writeString(dir.resolve("config.yml"), """
                agora-address: agora:9090
                node-id: lobby-01
                agora-token: s3cret
                login-timeout-ms: 7000
                """);

        Map<String, String> values = ConfigFile.resolve(Map.of(), dir);
        NodeConfig config = NodeConfig.fromEnv(values);

        assertThat(config.address()).isEqualTo("agora:9090");
        assertThat(config.nodeId()).isEqualTo("lobby-01");
        assertThat(config.token()).isEqualTo("s3cret");
        assertThat(values).containsEntry("PANTHEON_LOGIN_TIMEOUT_MS", "7000");
    }

    @Test
    void invalidEntryIsRefusedWithoutItsValue() throws Exception {
        Files.writeString(dir.resolve("config.yml"), "node-id: lobby-01\nlogin-timeout-ms: soon\n");

        assertThatThrownBy(() -> ConfigFile.resolve(Map.of(), dir)).isInstanceOf(NodeConfigException.class)
                .hasMessageContaining("config.yml.bak").hasMessageNotContaining("soon");
        assertThat(dir.resolve("config.yml.bak")).content().contains("login-timeout-ms: soon");
    }
}
