package eu.ciechanowiec.airness.maven.asset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Verifies how the deny rules of an agent runtime settings file are read and removed, and how its enabled plugins
 * are read.
 */
class ClaudeSettingsTest {

    @Test
    @SneakyThrows
    void readsTheStringRulesOfTheDenyList(@TempDir Path directory) {
        Path settings = Files.writeString(
            directory.resolve("settings.json"), """
                {
                  // The runtime accepts comments and trailing commas.
                  "permissions": {
                    "deny": ["Edit(src/generated-types.ts)", 7, "Edit(src/importMap.js)",],
                    "allow": ["Bash(mvn verify)"]
                  }
                }
                """
        );
        assertEquals(
            List.of("Edit(src/generated-types.ts)", "Edit(src/importMap.js)"),
            ClaudeSettings.denials(settings),
            "only string rules are rules, and comments and trailing commas are read as the runtime reads them"
        );
    }

    @Test
    @SneakyThrows
    void readsNoRuleFromAnAbsentOrUnreadableFile(@TempDir Path directory) {
        Path settings = directory.resolve("settings.json");
        assertEquals(List.of(), ClaudeSettings.denials(settings), "an absent file carries no rule");
        Files.writeString(settings, "{\"permissions\": {\"deny\": [\"Edit(a.ts)\"");
        assertEquals(List.of(), ClaudeSettings.denials(settings), "an unreadable file denies nothing");
        Files.writeString(settings, "{\"permissions\": {\"deny\": \"Edit(a.ts)\"}}");
        assertEquals(List.of(), ClaudeSettings.denials(settings), "a non-list holds no rule");
    }

    @Test
    @SneakyThrows
    void removesOnlyTheDenialsNamed(@TempDir Path directory) {
        Path settings = directory.resolve("settings.json");
        List<String> retired = List.of("Edit(rewrite.yml)", "Edit(gone.yaml)");
        ClaudeSettings.removeDenials(settings, retired);
        assertTrue(Files.notExists(settings), "an absent file is not created");
        Files.writeString(
            settings, """
                {
                  "model": "opus",
                  "permissions": {
                    "deny": ["Edit(rewrite.yml)", 7, "Bash(rm)", "Read(rewrite.yml)", "Edit(rewrite.yml)"],
                    "allow": ["Edit(rewrite.yml)"]
                  }
                }
                """
        );
        ClaudeSettings.removeDenials(settings, retired);
        String written = """
            {
              "model": "opus",
              "permissions": {
                "deny": [
                  7,
                  "Bash(rm)",
                  "Read(rewrite.yml)"
                ],
                "allow": [
                  "Edit(rewrite.yml)"
                ]
              }
            }
            """;
        assertEquals(written, Files.readString(settings), "whatever else the project wrote stays");
        String compact = "{\"permissions\": {\"deny\": [\"Bash(rm)\"]}}";
        Files.writeString(settings, compact);
        ClaudeSettings.removeDenials(settings, retired);
        assertEquals(compact, Files.readString(settings), "a file without such a denial is not rewritten");
    }

    @Test
    @SneakyThrows
    void removesWhatTheRemovalLeavesEmpty(@TempDir Path directory) {
        Path settings = directory.resolve("settings.json");
        List<String> retired = List.of("Edit(.editorconfig)");
        Files.writeString(settings, "{\"model\": \"opus\", \"permissions\": {\"deny\": [\"Edit(.editorconfig)\"]}}");
        ClaudeSettings.removeDenials(settings, retired);
        assertEquals("{\n  \"model\": \"opus\"\n}\n", Files.readString(settings), "no empty list stays behind");
        Files.writeString(settings, "{\"permissions\": {\"deny\": [\"Edit(.editorconfig)\"]}}");
        ClaudeSettings.removeDenials(settings, retired);
        assertTrue(Files.notExists(settings), "a file that held nothing else goes");
    }

    @Test
    void readsNoPluginFromAbsentSettings(@TempDir Path root) {
        createRepository(root);
        assertEquals(List.of(), ClaudeSettings.enabledPlugins(root));
    }

    @Test
    void readsNoPluginFromSettingsThatNameNone(@TempDir Path root) {
        createRepository(root);
        writeShared(root, "{\"model\": \"opus\"}");
        assertEquals(List.of(), ClaudeSettings.enabledPlugins(root));
    }

    @Test
    void readsOnlyThePluginsSetToTrue(@TempDir Path root) {
        createRepository(root);
        writeShared(root, "{\"enabledPlugins\": {\"design@official\": true, \"review@official\": false}}");
        assertEquals(List.of("design@official"), ClaudeSettings.enabledPlugins(root));
    }

    @Test
    @SneakyThrows
    void readsNoPluginFromSettingsGitIgnores(@TempDir Path root) {
        createRepository(root);
        writeShared(root, "{\"enabledPlugins\": {\"design@official\": true}}");
        Files.writeString(root.resolve(".gitignore"), "/.claude/settings.json\n");
        assertEquals(List.of(), ClaudeSettings.enabledPlugins(root));
    }

    @SneakyThrows
    private static void createRepository(Path root) {
        Process git = new ProcessBuilder("git", "init", "--quiet", root.toString()).start();
        assertEquals(0, git.waitFor());
    }

    @SneakyThrows
    private static void writeShared(Path root, String content) {
        Files.writeString(Files.createDirectories(root.resolve(".claude")).resolve("settings.json"), content);
    }
}
