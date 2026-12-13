package eu.ciechanowiec.airness.maven.toolchain;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * A refresh moves each tool to the newest release of its pinned line and names every move, a Playwright browser to the
 * release and revision Playwright drives, and leaves a manifest whose every tool is newest as it was.
 */
class ToolchainRefreshTest {

    private static final String MANIFEST = """
        docker.version=29.10.2
        docker.base.linux-x64=https://example.org/x86_64/
        docker.archive=docker-29.10.2.tgz
        docker.sha256.linux-x64=old
        maven.version=3.10.2
        maven.base=https://example.org/3.10.2/
        maven.archive=apache-maven-3.10.2-bin.tar.gz
        maven.sha256=old
        """;

    @Test
    void movesEachToolToTheNewestReleaseOfItsLine() {
        ToolchainRefresh refresh = new ToolchainRefresh(
            (tool, _) -> "docker".equals(tool) ? List.of("29.10.2", "29.11.1", "30.0.0") : List.of("3.10.2"),
            _ -> Optional.empty(), address -> "sum-of-" + address.getPath()
        );
        RefreshedManifest refreshed = refresh.refreshed(MANIFEST);
        assertAll(
            () -> assertEquals(List.of("docker 29.10.2 -> 29.11.1"), refreshed.moves()),
            () -> assertEquals(
                """
                    docker.version=29.11.1
                    docker.base.linux-x64=https://example.org/x86_64/
                    docker.archive=docker-29.11.1.tgz
                    docker.sha256.linux-x64=sum-of-/x86_64/docker-29.11.1.tgz
                    maven.version=3.10.2
                    maven.base=https://example.org/3.10.2/
                    maven.archive=apache-maven-3.10.2-bin.tar.gz
                    maven.sha256=old
                    """,
                refreshed.manifest()
            )
        );
    }

    @Test
    void leavesAManifestWhoseEveryToolIsNewestAsItWas() {
        ToolchainRefresh refresh = new ToolchainRefresh(
            (_, pinned) -> List.of(pinned), _ -> Optional.empty(), _ -> "unused"
        );
        RefreshedManifest refreshed = refresh.refreshed(MANIFEST);
        assertAll(
            () -> assertEquals(List.of(), refreshed.moves()),
            () -> assertEquals(MANIFEST, refreshed.manifest())
        );
    }

    @Test
    void movesABrowserToTheReleaseAndRevisionPlaywrightDrivesWhateverItsLine() {
        String manifest = """
            chromium.version=159.0.8154.6
            chromium.revision=1255
            chromium.base.linux-x64=https://example.org/cft/159.0.8154.6/linux64/
            chromium.archive.linux-x64=chrome-linux64.zip
            chromium.sha256.linux-x64=old
            chromium.directory=browsers/chromium-1255
            """;
        PlaywrightBrowser driven = new PlaywrightBrowser("160.0.8200.1", "1260");
        ToolchainRefresh refresh = new ToolchainRefresh(
            (_, _) -> List.of(), tool -> Optional.of(driven).filter(_ -> "chromium".equals(tool)),
            address -> "sum-of-" + address.getPath()
        );
        RefreshedManifest refreshed = refresh.refreshed(manifest);
        assertAll(
            () -> assertEquals(List.of("chromium 159.0.8154.6 -> 160.0.8200.1"), refreshed.moves()),
            () -> assertEquals(
                """
                    chromium.version=160.0.8200.1
                    chromium.revision=1260
                    chromium.base.linux-x64=https://example.org/cft/160.0.8200.1/linux64/
                    chromium.archive.linux-x64=chrome-linux64.zip
                    chromium.sha256.linux-x64=sum-of-/cft/160.0.8200.1/linux64/chrome-linux64.zip
                    chromium.directory=browsers/chromium-1260
                    """,
                refreshed.manifest()
            ),
            () -> assertEquals(
                List.of(), new ToolchainRefresh((_, _) -> List.of(), _ -> Optional.of(driven), _ -> "unused")
                    .refreshed(refreshed.manifest()).moves()
            ),
            () -> assertThrows(
                IllegalStateException.class,
                () -> new ToolchainRefresh((_, _) -> List.of(), _ -> Optional.empty(), _ -> "unused").refreshed(
                    manifest
                )
            )
        );
    }
}
