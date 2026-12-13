package eu.ciechanowiec.airness.maven.toolchain;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.maven.toolchain.manifest.ToolchainManifest;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Every pin is reported with the newest release of its line and the newest of all, fails once two newer lines are
 * listed, and fails when its listing cannot be read.
 */
class ToolchainFreshnessTest {

    private static final String MAVEN = "maven";
    private static final ToolchainManifest MANIFEST = new ToolchainManifest(
        Map.of("jdk.version", "25.0.5.1+2", "maven.version", "3.10.2", "ubuntu.version", "26.04.1")
    );

    @Test
    void reportsTheNewestReleaseOfThePinnedLineAndTheNewestOfAll() {
        ToolchainFreshness freshness = ToolchainFreshness.of(
            MANIFEST, (tool, _) -> switch (tool) {
                case "jdk" -> List.of("25.0.5.1+2", "25.0.6+7", "29.0.1+3");
                case "maven" -> List.of("3.10.1", "3.10.2", "3.10.3", "4.0.0-rc-7", "4.0.1");
                default -> List.of("26.04", "26.04.1");
            }
        );
        assertAll(
            () -> assertEquals(
                List.of(
                    "jdk 25.0.5.1+2 -> 25.0.6+7", "jdk 25.0.5.1+2 -> 29.0.1+3",
                    "maven 3.10.2 -> 3.10.3", "maven 3.10.2 -> 4.0.1"
                ), freshness.updates()
            ),
            () -> assertEquals(List.of(), freshness.trailing()),
            () -> assertEquals(List.of(), freshness.unread())
        );
    }

    @Test
    void failsAPinOnceTwoNewerLinesAreListed() {
        ToolchainFreshness freshness = ToolchainFreshness.of(
            MANIFEST, (tool, pinned) -> "ubuntu".equals(tool) ? List.of("26.04.1", "28.04.2", "30.04") : List.of(pinned)
        );
        assertEquals(
            List.of("ubuntu 26.04.1 trails 2 newer release lines, the newest being 30.04"), freshness.trailing()
        );
    }

    @Test
    void failsAPinWhoseListingCannotBeRead() {
        ToolchainFreshness freshness = ToolchainFreshness.of(
            MANIFEST, (tool, pinned) -> {
                if (MAVEN.equals(tool)) {
                    throw new IllegalStateException("https://repo1.maven.org answered with HTTP 503");
                }
                return List.of(pinned);
            }
        );
        List<Findings> findings = freshness.findings();
        assertAll(
            () -> assertEquals(List.of("maven: https://repo1.maven.org answered with HTTP 503"), freshness.unread()),
            () -> assertEquals(2, findings.size()),
            () -> assertTrue(findings.getLast().headline().startsWith("Toolchain release listings"))
        );
    }

    @Test
    void ordersTemurinBuildsByTheirBuildNumberAndNamesEachReleaseByItsLine() {
        assertAll(
            () -> assertTrue(ToolchainFreshness.order("jdk").compare("25.0.5+9", "25.0.5.1+2") < 0),
            () -> assertTrue(ToolchainFreshness.order("ubuntu").compare("26.04.1", "26.04") > 0),
            () -> assertEquals(26, ToolchainFreshness.line("26.04.1")),
            () -> assertEquals(25, ToolchainFreshness.line("25.0.5.1+2"))
        );
    }
}
