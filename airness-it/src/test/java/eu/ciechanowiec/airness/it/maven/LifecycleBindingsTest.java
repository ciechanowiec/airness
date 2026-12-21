package eu.ciechanowiec.airness.it.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("maven")
@ResourceLock("maven")
class LifecycleBindingsTest {

    private static final String PASSED = "Tests run: 1, Failures: 0, Errors: 0, Skipped: 0, .* in org[.]sample[.]";

    @Test
    void aCleanInstalledParentConsumerVerifies() {
        Execution run = MavenConsumerFixtures.lifecycle();
        assertEquals(0, run.status(), run::toString);
    }

    @Test
    void theConsumerTestsReadTheManagedGitConfiguration() {
        Execution run = MavenConsumerFixtures.lifecycle();
        assertTrue(run.matches(PASSED + "GitConfigurationTest"), run::toString);
    }

    @Test
    void anEscapedInvisibleSpacePassesTypographyAndCheckstyle() {
        Execution run = MavenConsumerFixtures.lifecycle();
        assertTrue(run.matches(PASSED + "GroupingTest"), run::toString);
    }

    @Test
    void checkstyleIsSelectedFromTheInstalledParent() {
        Execution run = MavenConsumerFixtures.lifecycle();
        assertTrue(run.matches("checkstyle:[^:]+:check"), run::toString);
    }

    @Test
    void pmdAndCpdAreBothBound() {
        Execution run = MavenConsumerFixtures.lifecycle();
        assertTrue(run.matches("pmd:[^:]+:cpd-check"), run::toString);
    }

    @Test
    void compilerMetadataIsCheckedAfterCompilation() {
        Execution run = MavenConsumerFixtures.lifecycle();
        assertTrue(
            run.matches("airness:[^ ]+:compiler-parameters \\(airness-compiler-parameters\\)"), run::toString
        );
    }

    @Test
    void currentBuildCoverageEvidenceIsChecked() {
        Execution run = MavenConsumerFixtures.lifecycle();
        assertTrue(run.matches("airness:[^ ]+:coverage-evidence \\(airness-coverage-evidence\\)"), run::toString);
    }

    @Test
    void theFinalArchiveIsInspected() {
        Execution run = MavenConsumerFixtures.lifecycle();
        assertTrue(run.matches("airness:[^ ]+:artifact-content \\(airness-artifact\\)"), run::toString);
    }

    @Test
    void theSbomIsMadeToDescribeTheFinishedArchive() {
        Execution run = MavenConsumerFixtures.lifecycle();
        assertTrue(run.matches("airness:[^ ]+:shipped-sbom \\(airness-shipped-sbom\\)"), run::toString);
    }

    @Test
    void treeStateIsSnapshottedBeforeWork() {
        Execution run = MavenConsumerFixtures.lifecycle();
        assertTrue(run.matches("airness:[^ ]+:tree-snapshot \\(airness-preflight\\)"), run::toString);
    }

    @Test
    void treeStateIsVerifiedAfterWork() {
        Execution run = MavenConsumerFixtures.lifecycle();
        assertTrue(run.matches("airness:[^ ]+:tree-verify \\(airness-governance\\)"), run::toString);
    }

    @Test
    void softwareRefusedByNameIsCheckedBeforeTheVersionCheck() {
        Execution run = MavenConsumerFixtures.lifecycle();
        assertTrue(run.matches("airness:[^ ]+:blocklist \\(airness-blocklist\\)"), run::toString);
    }
}
