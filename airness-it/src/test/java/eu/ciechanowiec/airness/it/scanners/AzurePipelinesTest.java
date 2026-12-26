package eu.ciechanowiec.airness.it.scanners;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("scanners")
@ResourceLock("scanners")
class AzurePipelinesTest {

    @Test
    void aPipelineWithExpressionsAVendorTaskAndATemplatePasses() {
        assertEquals(0, Run.CLEAN.status(), Run.CLEAN::toString);
    }

    @Test
    void thePipelineItsTemplateAndTheirScriptsAreFound() {
        assertTrue(
            Run.CLEAN.matches("Azure Pipelines: 1 pipeline[(]s[)], 1 template[(]s[)] and 2 shell script[(]s[)]"),
            Run.CLEAN::toString
        );
    }

    @Test
    void aBrokenTemplateFails() {
        assertEquals(1, Run.BROKEN.status(), Run.BROKEN::toString);
    }

    @Test
    void theUnknownKeyIsNamedAtItsLine() {
        assertTrue(Run.BROKEN.matches("ci/steps.yml:8: holds the unknown key displayNam"), Run.BROKEN::toString);
    }

    @Test
    void theTemplateThatIsNotThereIsNamedAtItsLine() {
        assertTrue(Run.BROKEN.matches("ci/steps.yml:9: names the template ci/gone.yml"), Run.BROKEN::toString);
    }

    @Test
    void theConditionThatNamesNoStatusIsNamedAtItsLine() {
        assertTrue(
            Run.BROKEN.matches("ci/steps.yml:11: the condition eq[(].*[)] names no status"), Run.BROKEN::toString
        );
    }

    @Test
    void theUnsafeExpansionIsNamedAtItsLineOfTheDefinition() {
        assertTrue(Run.BROKEN.matches("ci/steps.yml:7 SC2086"), Run.BROKEN::toString);
    }

    /**
     * The Azure Pipelines builds of the scanner consumer.
     */
    private static final class Run {

        private static final Execution CLEAN = ScannerFixtures.execution("azure_clean");
        private static final Execution BROKEN = ScannerFixtures.execution("azure_broken");
    }
}
