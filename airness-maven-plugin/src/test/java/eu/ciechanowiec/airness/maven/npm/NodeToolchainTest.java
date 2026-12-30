package eu.ciechanowiec.airness.maven.npm;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.report.ReportPackage;
import eu.ciechanowiec.airness.maven.toolchain.manifest.ToolchainManifest;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The Node and pnpm the toolchain manifest pins are found on the path, as the toolchain puts them there, and listed
 * for the compliance report by the archive each platform installs.
 */
class NodeToolchainTest {

    private static final String EXECUTABLE = "rwxr-xr-x";

    @TempDir
    private Path directory;

    @Test
    void namesThePinnedVersions() {
        assertTrue(
            NodeToolchain.pinned().description().matches("Node \\d+\\.\\d+\\.\\d+ and pnpm \\d+\\.\\d+\\.\\d+"),
            NodeToolchain.pinned().description()
        );
    }

    @Test
    void listsEachToolByTheArchiveEveryPlatformInstalls() {
        ToolchainManifest manifest = ToolchainManifest.shipped();
        assertAll(
            Stream.of("linux-x64", "linux-arm64", "macos-arm64").map(
                platform -> () -> listsByTheArchiveOf(new NodeToolchain(manifest, platform), platform)
            )
        );
    }

    private static void listsByTheArchiveOf(NodeToolchain toolchain, String platform) {
        List<ReportPackage> packages = toolchain.packages("com.example:web:pom:1");
        String node = packages.getFirst().coordinate();
        String pnpm = packages.getLast().coordinate();
        String npmPlatform = platform.replace("macos", "darwin");
        assertAll(
            () -> assertTrue(node.matches("pkg:generic/toolchain/node@[\\d.]+\\?checksum=sha256:[0-9a-f]{64}"), node),
            () -> assertTrue(
                pnpm.matches("pkg:npm/%40pnpm/exe\\." + npmPlatform + "@[\\d.]+\\?checksum=sha256:[0-9a-f]{64}"),
                pnpm
            ),
            () -> assertEquals(
                List.of(List.of("MIT"), List.of("MIT")), packages.stream().map(ReportPackage::licenses).toList()
            )
        );
    }

    @Test
    void refusesAPlatformTheManifestDoesNotCover() {
        NodeToolchain elsewhere = new NodeToolchain(ToolchainManifest.shipped(), "freebsd-x64");
        IllegalStateException refusal = assertThrows(IllegalStateException.class, () -> elsewhere.packages("m"));
        assertTrue(String.valueOf(refusal.getMessage()).endsWith("for freebsd-x64"), refusal.getMessage());
    }

    @Test
    @SneakyThrows
    void runsTheFirstExecutableNodeAndPnpmOnThePath() {
        Path empty = Files.createDirectories(this.directory.resolve("empty"));
        Path inert = Files.createDirectories(this.directory.resolve("inert"));
        Path toolchain = Files.createDirectories(this.directory.resolve("toolchain"));
        Path later = Files.createDirectories(this.directory.resolve("later"));
        Files.writeString(inert.resolve("node"), "not executable");
        Stream.of(toolchain, later).flatMap(holder -> Stream.of(holder.resolve("node"), holder.resolve("pnpm")))
            .forEach(NodeToolchainTest::executable);
        String path = String.join(
            File.pathSeparator, empty.toString(), "", inert.toString(), toolchain.toString(),
            later.toString()
        );
        NodeTools tools = NodeToolchain.pinned().onPath(path);
        assertAll(
            () -> assertEquals(toolchain.resolve("node"), tools.node()),
            () -> assertEquals(toolchain.resolve("pnpm"), tools.pnpm())
        );
    }

    @Test
    @SneakyThrows
    void namesTheToolchainWhenThePathHoldsNoNodeOrPnpm() {
        Path node = Files.createDirectories(this.directory.resolve("node-only"));
        executable(node.resolve("node"));
        NodeToolchain toolchain = NodeToolchain.pinned();
        IllegalStateException missing = assertThrows(
            IllegalStateException.class, () -> toolchain.onPath(node.toString())
        );
        assertAll(
            () -> assertTrue(
                String.valueOf(missing.getMessage()).startsWith("No pnpm is on the path"), missing.getMessage()
            ),
            () -> assertTrue(String.valueOf(missing.getMessage()).contains("sh .airness/toolchain.sh run mvn")),
            () -> assertThrows(IllegalStateException.class, () -> toolchain.onPath(""))
        );
    }

    @SneakyThrows
    private static void executable(Path file) {
        Files.writeString(file, "#!/bin/sh\n");
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString(EXECUTABLE));
    }
}
