package eu.ciechanowiec.airness.maven.toolchain;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * A refresh moves each tool to the newest release of its pinned line and names every move, and leaves a manifest
 * whose every tool is newest as it was.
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
            address -> "sum-of-" + address.getPath()
        );
        ToolchainRefresh.Refreshed refreshed = refresh.refreshed(MANIFEST);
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
        ToolchainRefresh refresh = new ToolchainRefresh((_, pinned) -> List.of(pinned), _ -> "unused");
        ToolchainRefresh.Refreshed refreshed = refresh.refreshed(MANIFEST);
        assertAll(
            () -> assertEquals(List.of(), refreshed.moves()),
            () -> assertEquals(MANIFEST, refreshed.manifest())
        );
    }
}
