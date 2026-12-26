package eu.ciechanowiec.airness.maven.scanner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class OpentofuCommandsTest {

    private static final String NETWORK = "--network";
    private static final String NONE = "none";

    @Test
    void checksTheFormatOfTheWholeTreeWithoutWritingIt() {
        assertEquals(List.of("fmt", "-check", "-recursive", "-list=true", "-no-color"), OpentofuCommands.format());
    }

    @Test
    void initializesFromTheReadOnlyLockWithTheNetworkAndHostRoots(@TempDir Path directory) {
        OpentofuWorkspace workspace = workspace(directory, Optional.of("501:20"));
        List<String> command = OpentofuCommands.of(process(directory), workspace, "init", Path.of("infra/live"));

        assertFalse(command.contains(NETWORK), "initialization downloads the providers the lock file pins");
        assertTrue(command.containsAll(List.of("init", "-backend=false", "-lockfile=readonly", "-input=false")));
        assertTrue(command.contains("type=bind,source=" + workspace.providers() + ",target=/providers"));
        assertTrue(command.contains("type=bind,source=" + workspace.roots() + ",target=/opt/hostca,readonly"));
        assertTrue(command.contains("SSL_CERT_DIR=/opt/hostca"));
        assertEquals("/input/infra/live", command.get(command.indexOf("--workdir") + 1));
        assertEquals("501:20", command.get(command.indexOf("--user") + 1));
        assertTrue(command.containsAll(List.of("--cap-drop=ALL", "--security-opt=no-new-privileges")));
        assertEquals(ScannerTools.image("tofu"), command.get(command.indexOf("init") - 1));
    }

    @Test
    void validatesWithoutTheNetworkOrHostRoots(@TempDir Path directory) {
        OpentofuWorkspace workspace = workspace(directory, Optional.empty());
        List<String> command = OpentofuCommands.of(process(directory), workspace, "validate", Path.of(""));

        assertEquals(NONE, command.get(command.indexOf(NETWORK) + 1));
        assertTrue(command.contains("type=bind,source=" + workspace.providers() + ",target=/providers,readonly"));
        assertFalse(command.stream().anyMatch(argument -> argument.contains("/opt/hostca")));
        assertFalse(command.contains("--user"), "a file system without owners has nobody to run as");
        assertEquals("/input", command.get(command.indexOf("--workdir") + 1));
        assertEquals(List.of("validate", "-json", "-no-color"), command.subList(command.size() - 3, command.size()));
        assertEquals(1, Collections.frequency(command, "--rm"));
    }

    @Test
    void testsWithoutTheNetworkOrHostRoots(@TempDir Path directory) {
        OpentofuWorkspace workspace = workspace(directory, Optional.of("501:20"));
        List<String> command = OpentofuCommands.of(process(directory), workspace, "test", Path.of("infra/live"));

        assertEquals(NONE, command.get(command.indexOf(NETWORK) + 1));
        assertFalse(command.stream().anyMatch(argument -> argument.contains("/opt/hostca")));
        assertEquals("/input/infra/live", command.get(command.indexOf("--workdir") + 1));
        assertEquals(List.of("test", "-json", "-no-color"), command.subList(command.size() - 3, command.size()));
    }

    @Test
    void showsTheConfigurationRatherThanTheStateWithoutTheNetwork(@TempDir Path directory) {
        OpentofuWorkspace workspace = workspace(directory, Optional.empty());
        List<String> command = OpentofuCommands.of(process(directory), workspace, "show", Path.of("infra/live"));

        assertEquals(NONE, command.get(command.indexOf(NETWORK) + 1));
        assertEquals(
            List.of("show", "-json", "-no-color", "-config"), command.subList(command.size() - 4, command.size())
        );
    }

    @Test
    void refusesAnImageTheInstalledPolicyDoesNotOwn(@TempDir Path directory) {
        ScannerProcess foreign = new ScannerProcess(
            "ghcr.io/example/opentofu:1.0@sha256:" + "a".repeat(64), tree(directory)
        );
        OpentofuWorkspace workspace = workspace(directory, Optional.empty());

        assertThrows(
            IllegalArgumentException.class, () -> OpentofuCommands.of(foreign, workspace, "init", Path.of(""))
        );
        assertThrows(
            IllegalArgumentException.class, () -> OpentofuCommands.of(foreign, workspace, "validate", Path.of(""))
        );
    }

    private static ScannerProcess process(Path directory) {
        return new ScannerProcess(ScannerTools.image("tofu"), tree(directory));
    }

    private static ScannerTree tree(Path directory) {
        return new ScannerTree(directory.resolve("output"), directory.resolve("input"));
    }

    private static OpentofuWorkspace workspace(Path directory, Optional<String> owner) {
        return new OpentofuWorkspace(directory.resolve("providers"), directory.resolve("roots"), owner);
    }
}
