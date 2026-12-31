package eu.ciechanowiec.airness.maven.toolchain;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.maven.toolchain.manifest.ToolScope;
import eu.ciechanowiec.airness.maven.toolchain.manifest.ToolchainManifest;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The JDK and Maven are read from the build itself, a browser is found in the directory its variable names, and every
 * other tool the manifest installs is asked on the path and named by the first dotted number it prints.
 */
class MachineProbeTest {

    @Test
    void namesATemurinBuildByItsReleaseAndAnyOtherJdkByItsVendor() {
        MachineProbe temurin = probe(Map.of("java.vendor.version", "Temurin-25.0.5.1+2"));
        MachineProbe other = probe(
            Map.of("java.vendor", "Oracle Corporation", "java.runtime.version", "25.0.1+8-LTS")
        );
        assertAll(
            () -> assertEquals(ToolAnswer.named("25.0.5.1+2"), temurin.version("jdk")),
            () -> assertEquals(ToolAnswer.named("Oracle Corporation 25.0.1+8-LTS"), other.version("jdk"))
        );
    }

    @Test
    void readsMavenFromTheBuild() {
        assertAll(
            () -> assertEquals(ToolAnswer.named("3.10.2"), probe(Map.of("maven.version", "3.10.2")).version("maven")),
            () -> assertEquals(ToolAnswer.silent(""), probe(Map.of()).version("maven"))
        );
    }

    @Test
    void namesEveryOtherToolByTheFirstDottedNumberItPrints() {
        Map<List<String>, String> outputs = Map.of(
            MachineProbe.command("docker"), "29.10.2",
            MachineProbe.command("compose"), "v5.8.1",
            MachineProbe.command("buildx"), "github.com/docker/buildx v0.39.1 8a2b3c4",
            MachineProbe.command("jq"), "jq-1.8.2",
            MachineProbe.command("node"), "v26.13.1",
            MachineProbe.command("pnpm"), "12.23.0",
            MachineProbe.command("opentofu"), "OpenTofu v1.13.11\non linux_arm64"
        );
        MachineProbe probe = new MachineProbe(command -> ToolAnswer.named(outputs.getOrDefault(command, "")), Map.of());
        assertAll(
            () -> assertEquals(ToolAnswer.named("29.10.2"), probe.version("docker")),
            () -> assertEquals(ToolAnswer.named("5.8.1"), probe.version("compose")),
            () -> assertEquals(ToolAnswer.named("0.39.1"), probe.version("buildx")),
            () -> assertEquals(ToolAnswer.named("1.8.2"), probe.version("jq")),
            () -> assertEquals(ToolAnswer.named("26.13.1"), probe.version("node")),
            () -> assertEquals(ToolAnswer.named("12.23.0"), probe.version("pnpm")),
            () -> assertEquals(ToolAnswer.named("1.13.11"), probe.version("opentofu"))
        );
    }

    @Test
    void keepsWhyAToolNamedNoRelease() {
        MachineProbe silent = new MachineProbe(_ -> ToolAnswer.named("no release here"), Map.of());
        MachineProbe failed = new MachineProbe(_ -> ToolAnswer.silent("Cannot connect"), Map.of());
        assertAll(
            () -> assertEquals(ToolAnswer.silent("it printed no release: no release here"), silent.version("docker")),
            () -> assertEquals(ToolAnswer.silent("Cannot connect"), failed.version("compose")),
            () -> assertEquals(ToolAnswer.silent("Cannot connect"), failed.daemon())
        );
    }

    @Test
    void asksTheDaemonForItsRelease() {
        MachineProbe probe = new MachineProbe(
            command -> ToolAnswer.named(command.contains("{{.Server.Version}}") ? "29.5.2" : "29.7.2"), Map.of()
        );
        assertEquals(ToolAnswer.named("29.5.2"), probe.daemon());
    }

    @Test
    void knowsHowToAskEveryToolTheShippedManifestInstallsBesideTheBuildsOwn() {
        ToolchainManifest manifest = ToolchainManifest.shipped();
        List<String> asked = manifest.tools().stream()
            .filter(tool -> manifest.scope(tool) != ToolScope.IMAGE)
            .filter(tool -> !List.of("jdk", "maven").contains(tool))
            .filter(tool -> manifest.directory(tool).isEmpty())
            .toList();
        assertAll(
            () -> assertFalse(asked.isEmpty()),
            () -> asked.forEach(MachineProbe::command),
            () -> assertThrows(IllegalStateException.class, () -> MachineProbe.command("ubuntu"))
        );
    }

    @Test
    @SneakyThrows
    void findsAnEntryInTheDirectoryAVariableNames(@TempDir Path browsers) {
        Files.createDirectories(browsers.resolve("chromium-1255"));
        Files.writeString(browsers.resolve("chromium-1248"), "a file, not a browser");
        MachineProbe probe = new MachineProbe(
            _ -> ToolAnswer.silent(""), Map.of(), Map.of("BROWSERS", browsers.toString(), "EMPTY", "")
        );
        assertAll(
            () -> assertTrue(probe.holds("BROWSERS", "chromium-1255")),
            () -> assertFalse(probe.holds("BROWSERS", "chromium-1248")),
            () -> assertFalse(probe.holds("BROWSERS", "chromium-1260")),
            () -> assertFalse(probe.holds("EMPTY", "chromium-1255")),
            () -> assertFalse(probe.holds("UNSET", "chromium-1255"))
        );
    }

    @Test
    void readsTheJdkRunningThisBuild() {
        MachineProbe probe = MachineProbe.running(_ -> ToolAnswer.silent(""), "3.10.2");
        assertAll(
            () -> assertFalse(probe.version("jdk").release().orElseThrow().isBlank()),
            () -> assertEquals(ToolAnswer.named("3.10.2"), probe.version("maven"))
        );
    }

    private static MachineProbe probe(Map<String, String> runtime) {
        return new MachineProbe(_ -> ToolAnswer.silent(""), runtime);
    }
}
