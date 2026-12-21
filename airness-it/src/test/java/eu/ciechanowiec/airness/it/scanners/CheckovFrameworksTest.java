package eu.ciechanowiec.airness.it.scanners;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("scanners")
@ResourceLock("scanners")
class CheckovFrameworksTest {

    @Test
    void realTerraformKubernetesHelmAndKustomizeInputsPass() {
        assertEquals(0, Run.FRAMEWORKS.status(), Run.FRAMEWORKS::toString);
    }

    @Test
    void terraformIsActuallyInvoked() {
        assertTrue(Run.FRAMEWORKS.matches("Checkov terraform:"), Run.FRAMEWORKS::toString);
    }

    @Test
    void kubernetesIsActuallyInvoked() {
        assertTrue(Run.FRAMEWORKS.matches("Checkov kubernetes:"), Run.FRAMEWORKS::toString);
    }

    @Test
    void helmIsActuallyInvoked() {
        assertTrue(Run.FRAMEWORKS.matches("Checkov helm:"), Run.FRAMEWORKS::toString);
    }

    @Test
    void kustomizeIsActuallyInvoked() {
        assertTrue(Run.FRAMEWORKS.matches("Checkov kustomize:"), Run.FRAMEWORKS::toString);
    }

    @Test
    void anAttributeFilterStillPermitsSilentZoneExpansion() {
        assertEquals(1, Run.ZONES_OPEN.status(), Run.ZONES_OPEN::toString);
    }

    @Test
    void theNewAvailabilityZoneRuleIsEnforced() {
        assertTrue(Run.ZONES_OPEN.matches("CKV_AWS_394"), Run.ZONES_OPEN::toString);
    }

    @Test
    void explicitlySelectedZoneIdentitiesPass() {
        assertEquals(0, Run.ZONES_PINNED.status(), Run.ZONES_PINNED::toString);
    }

    @Test
    void pinnedIdentitiesClearTheAvailabilityZoneFinding() {
        assertFalse(Run.ZONES_PINNED.matches("CKV_AWS_394"), Run.ZONES_PINNED::toString);
    }

    @Test
    void realTerraformSecurityFindingsBlockVerification() {
        assertEquals(1, Run.TERRAFORM.status(), Run.TERRAFORM::toString);
    }

    @Test
    void terraformFindingsRetainTheirCheckovIdentifiers() {
        assertTrue(Run.TERRAFORM.matches("CKV.*AWS_"), Run.TERRAFORM::toString);
    }

    @Test
    void anIacParseFailureIsNeverReportOnlySuccess() {
        assertEquals(1, Run.PARSE.status(), Run.PARSE::toString);
    }

    @Test
    void theParseFailureIsWhatFailsTheScan() {
        assertTrue(Run.PARSE.matches("parsing[_ ]errors"), Run.PARSE::toString);
    }

    /**
     * The Checkov builds of the scanner consumer's Terraform, Kubernetes, Helm and Kustomize inputs.
     */
    private static final class Run {

        private static final Execution FRAMEWORKS = ScannerFixtures.execution("checkov_frameworks");
        private static final Execution ZONES_OPEN = ScannerFixtures.execution("checkov_zones_open");
        private static final Execution ZONES_PINNED = ScannerFixtures.execution("checkov_zones_pinned");
        private static final Execution TERRAFORM = ScannerFixtures.execution("checkov_terraform");
        private static final Execution PARSE = ScannerFixtures.execution("checkov_parse");
    }
}
