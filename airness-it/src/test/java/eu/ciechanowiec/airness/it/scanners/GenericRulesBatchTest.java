package eu.ciechanowiec.airness.it.scanners;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("scanners")
@ResourceLock("scanners")
class GenericRulesBatchTest {

    @Test
    void everyPlantedDefectIsReportedWithoutStoppingTheBatch() {
        assertEquals(0, Run.BATCH.status(), Run.BATCH::toString);
    }

    @Test
    void imageIntegrityNamesTheTruncatedImage() {
        assertTrue(Run.BATCH.matches("public/broken[.]png: truncated PNG [(]no IEND chunk[)]"), Run.BATCH::toString);
    }

    @Test
    void environmentCoherenceNamesTheUndocumentedComposeVariable() {
        assertTrue(Run.BATCH.matches("DB_PASSWORD in compose[.]yaml"), Run.BATCH::toString);
    }

    @Test
    void composeIsolationNamesTheHostPortEveryCheckoutAsksFor() {
        assertTrue(Run.BATCH.matches("compose[.]yaml:7: database publishes host port 5432"), Run.BATCH::toString);
    }

    @Test
    void composeIsolationNamesTheContainerNameEveryCheckoutAsksFor() {
        assertTrue(Run.BATCH.matches("compose[.]yaml:4: database is named shared-database"), Run.BATCH::toString);
    }

    @Test
    void containerHardeningNamesThePrivilegedService() {
        assertTrue(Run.BATCH.matches("compose[.]yaml:5: database runs privileged"), Run.BATCH::toString);
    }

    @Test
    void containerHardeningNamesThePortPublishedBeyondLoopback() {
        assertTrue(
            Run.BATCH.matches("compose[.]yaml:7: database publishes 5432:5432 beyond loopback"),
            Run.BATCH::toString
        );
    }

    @Test
    void containerHardeningNamesTheCredentialTheComposeFileWrites() {
        assertTrue(Run.BATCH.matches("compose[.]yaml:10: database gives CACHE_TOKEN a value"), Run.BATCH::toString);
    }

    @Test
    void containerHardeningNamesTheCredentialTheDockerfileDeclares() {
        assertTrue(Run.BATCH.matches("Dockerfile:4: ARG NPM_TOKEN"), Run.BATCH::toString);
    }

    @Test
    void runnerImagesNameTheAliasedHostedRunnerWithItsReplacement() {
        assertTrue(
            Run.BATCH.matches("[.]github/workflows/ci[.]yml:7: ubuntu-latest - .*; use ubuntu-26[.]04"),
            Run.BATCH::toString
        );
    }

    @Test
    void agentDocumentationNamesTheMissingFile() {
        assertTrue(Run.BATCH.matches("AGENTS[.]md: docs/missing-guide[.]md"), Run.BATCH::toString);
    }

    @Test
    void skillsNameTheMissingFrontmatterAndTheMissingLink() {
        assertAll(
            () -> assertTrue(
                Run.BATCH.matches("[.]agents/skills/Release_Notes/SKILL[.]md [\\[]frontmatter[]]"), Run.BATCH::toString
            ),
            () -> assertTrue(
                Run.BATCH.matches(
                    "[.]agents/skills/Release_Notes [(]run mvn airness:assets-sync to repair the links[)]"
                ),
                Run.BATCH::toString
            )
        );
    }

    @Test
    void markdownNamesTheLinkToAFileNobodyCommitted() {
        assertTrue(Run.BATCH.matches("docs/guide[.]md:4: 'setup[.]md' names no committed file"), Run.BATCH::toString);
    }

    @Test
    void markdownNamesTheParagraphCutAcrossLines() {
        assertTrue(Run.BATCH.matches("docs/guide[.]md:3: the paragraph is cut across lines"), Run.BATCH::toString);
    }

    @Test
    void generatedFileDenialIsBoundInTheGenericParent() {
        assertTrue(Run.BATCH.matches("generated-denial [(]airness-governance-sources[)]"), Run.BATCH::toString);
    }

    @Test
    void theDockerfileIsLintedByThePinnedHadolint() {
        assertTrue(Run.BATCH.matches("Dockerfile:3 DL3018 "), Run.BATCH::toString);
    }

    // The consumer's own Dockerfile and the managed one of the dev container, .devcontainer/Dockerfile.
    @Test
    void bothComposeProjectsAreFound() {
        assertTrue(Run.BATCH.matches("Docker: 2 Dockerfile[(]s[)] and 2 compose project[(]s[)]"), Run.BATCH::toString);
    }

    @Test
    void dockerComposeNamesTheProjectThatDoesNotLoad() {
        assertTrue(Run.BATCH.matches("broken/compose[.]yaml: .*services must be a mapping"), Run.BATCH::toString);
    }

    @Test
    void theLoadableComposeProjectIsNotReported() {
        assertFalse(Run.BATCH.matches("^  compose[.]yaml: "), Run.BATCH::toString);
    }

    @Test
    void theWorkflowIsLintedByThePinnedActionlint() {
        assertTrue(Run.BATCH.matches("[.]github/workflows/ci[.]yml:9 [\\[]expression[]]"), Run.BATCH::toString);
    }

    /**
     * The report-only build of the consumer that carries every planted defect.
     */
    private static final class Run {

        private static final Execution BATCH = GenericRuleFixtures.batch();
    }
}
