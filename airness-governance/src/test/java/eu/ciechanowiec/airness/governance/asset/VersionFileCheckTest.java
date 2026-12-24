package eu.ciechanowiec.airness.governance.asset;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.GitFixture;
import eu.ciechanowiec.airness.governance.Verdicts;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The toolchain manifest is the one file that writes the version of a tool: the version files are filled from it, and
 * nothing a project adds can name another version beside them.
 */
class VersionFileCheckTest {

    private static final String TOOL_VERSIONS = ".tool-versions";
    private static final String NVMRC = ".nvmrc";
    private static final String MANIFEST = "maven.version=3.9.1\nnode.version=26.1.0\n";
    private static final String COPIES = "Version files beside the ones";
    private static final String REPEATED = "Tools Airness pins";
    private static final List<AssetSite> SITES = List.of(AssetSite.root(Set.of(Layer.NODE)));

    @TempDir
    private Path shipped;

    private AssetCatalogue catalogue() {
        return new AssetFixture(this.shipped, ".airness/toolchain.properties\tPINNED\n.tool-versions\tSECTION\n")
            .manifest(Layer.NODE, ".tool-versions\tSECTION\n.nvmrc\tPINNED\n")
            .ship(".airness/toolchain.properties", MANIFEST)
            .ship(TOOL_VERSIONS, "maven @toolchain:maven.version@\n")
            .ship(Layer.NODE, TOOL_VERSIONS, "nodejs @toolchain:node.version@\n")
            .ship(Layer.NODE, NVMRC, "@toolchain:node.version@\n")
            .catalogue();
    }

    private List<String> offences(Path root, String headline, String... unmanaged) {
        return Verdicts.offences(
            new VersionFileCheck(root, this.catalogue(), List.of(unmanaged), SITES).findings(), headline
        );
    }

    private Path synchronizedTree(GitFixture fixture) {
        Path root = fixture.root();
        new AssetSync(root, this.catalogue(), List.of(), SITES).write();
        return root;
    }

    @Test
    @SneakyThrows
    void fillsEveryVersionFileFromTheToolchainManifest() {
        Path root = this.synchronizedTree(new GitFixture("versions-filled").write("README.md", "x\n"));
        String expected = """
            # BEGIN AIRNESS MANAGED: generic
            maven 3.9.1
            # END AIRNESS MANAGED: generic

            # BEGIN AIRNESS MANAGED: node
            nodejs 26.1.0
            # END AIRNESS MANAGED: node
            """;
        assertAll(
            () -> assertEquals(expected, Files.readString(root.resolve(TOOL_VERSIONS))),
            () -> assertEquals("26.1.0\n", Files.readString(root.resolve(NVMRC))),
            () -> assertTrue(
                Verdicts.clean(new VersionFileCheck(root, this.catalogue(), List.of(), SITES).findings())
            )
        );
    }

    @Test
    @SneakyThrows
    void movesAVersionThatDriftedAndKeepsTheToolsOfTheProject() {
        Path root = this.synchronizedTree(
            new GitFixture("versions-drifted")
                .write(NVMRC, "24.0.0\n")
                .write(TOOL_VERSIONS, "awscli 2.30.0\n")
        );
        assertAll(
            () -> assertEquals("26.1.0\n", Files.readString(root.resolve(NVMRC))),
            () -> assertTrue(Files.readString(root.resolve(TOOL_VERSIONS)).endsWith("\n\nawscli 2.30.0\n")),
            () -> assertEquals(List.of(), this.offences(root, REPEATED))
        );
    }

    @Test
    void refusesACopyInAnotherDirectoryAndAFileAnotherManagerReads() {
        Path root = this.synchronizedTree(
            new GitFixture("versions-copies")
                .write("web/.nvmrc", "26\n")
                .write("web/.tool-versions", "nodejs 24.0.0\n")
                .write("service/.java-version", "21\n")
                .write(".node-version", "26\n")
                .write(".terraform-version", "1.5.0\n")
                .write(".sdkmanrc", "maven=3.9.0\n")
                .write("mise.toml", "[tools]\n")
                .write(".mise.local.toml", "[tools]\n")
                .write(".config/mise/config.toml", "[tools]\n")
                .write("docs/promise.toml", "[tools]\n")
        );
        String kept = " (keep the one Airness writes at the repository root)";
        String mise = " (mise reads the .tool-versions Airness writes)";
        assertEquals(
            List.of(
                ".config/mise/config.toml" + mise, ".mise.local.toml" + mise,
                ".node-version (fnm reads the .nvmrc Airness writes)",
                ".sdkmanrc (the .tool-versions and .java-version Airness writes name Maven and Java)",
                ".terraform-version (Airness bans Terraform, and OpenTofu is named by the .opentofu-version it writes)",
                "mise.toml" + mise, "service/.java-version" + kept, "web/.nvmrc" + kept, "web/.tool-versions" + kept
            ),
            this.offences(root, COPIES)
        );
    }

    @Test
    void refusesAVersionFileOfAToolTheRepositoryDoesNotHold() {
        Path root = this.synchronizedTree(new GitFixture("versions-absent").write(".opentofu-version", "1.9.0\n"));
        assertEquals(
            List.of(".opentofu-version (keep the one Airness writes at the repository root)"),
            this.offences(root, COPIES)
        );
    }

    @Test
    void refusesALineThatListsAPinnedToolAgainUnderAnyOfItsNames() {
        Path root = this.synchronizedTree(
            new GitFixture("versions-repeated").write(
                TOOL_VERSIONS, """
                    # tools of the project
                    awscli 2.30.0
                    nodejs 24.0.0
                    core:node 24.0.0
                    aqua:opentofu/opentofu 1.9.0 # infrastructure
                    java temurin-21
                    # maven 3.8.0
                    """
            )
        );
        String decided = " (the Airness toolchain decides its version)";
        assertEquals(
            List.of(
                ".tool-versions:11 nodejs" + decided, ".tool-versions:12 core:node" + decided,
                ".tool-versions:13 aqua:opentofu/opentofu" + decided, ".tool-versions:14 java" + decided
            ),
            this.offences(root, REPEATED)
        );
    }

    @Test
    void refusesToHandAVersionFileToTheProject() {
        Path root = this.synchronizedTree(new GitFixture("versions-taken").write("README.md", "x\n"));
        assertEquals(
            List.of(NVMRC), this.offences(root, "Version files this project may not take over", NVMRC, ".editorconfig")
        );
    }
}
