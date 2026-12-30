package eu.ciechanowiec.airness.it.containers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.ConsumerSteps;
import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

// The gate is bound in the installed parent, builds with the daemon, starts the wrapper's services empty and reaches
// them from the container on a network they share, and leaves no image behind.
@Tag("containers")
@ResourceLock("containers")
class ImageBootTest {

    private static final String BOOTS = "image_boots";
    private static final String REPORT = "image_report";
    private static final String UPGRADE = "image_upgrade";

    @Test
    void anImageThatMigratesTheEmptyDatabaseItIsGivenPasses() {
        Execution run = ImageFixtures.execution(BOOTS);
        assertEquals(0, run.status(), run::toString);
    }

    @Test
    void theGateBuildsAndBootsTheImage() {
        Execution run = ImageFixtures.execution(BOOTS);
        assertTrue(run.matches("Node gate image in [.] passed"), run::toString);
    }

    @Test
    void theWrapperStartsTheServicesEmptyWithNoPreparationRun() {
        Execution run = ImageFixtures.execution(BOOTS);
        assertTrue(
            ConsumerSteps.anyLineMatches(
                ImageFixtures.bootLog(), "answer empty, as the image gate asks, with no preparation run"
            ),
            run::toString
        );
    }

    @Test
    void theGateRemovesTheImageItBuiltOnceTheImagePasses() {
        assertTrue(
            ImageFixtures.imagesLeftAfter(BOOTS).isEmpty(),
            () -> "images left behind: " + ImageFixtures.imagesLeftAfter(BOOTS)
        );
    }

    @Test
    void theGateListsTheSystemPackagesOfTheImageItBuiltByThePinnedScanner() {
        Execution run = ImageFixtures.execution(BOOTS);
        assertTrue(
            ConsumerSteps.anyLineMatches(ImageFixtures.bootEvidence(), "\"purl\": ?\"pkg:apk/alpine/"), run::toString
        );
    }

    @Test
    void theGateRecordsTheVersionOfTheNodeTheImageRuns() {
        Execution run = ImageFixtures.execution(BOOTS);
        assertTrue(
            ConsumerSteps.anyLineMatches(ImageFixtures.bootEvidence(), "\"/usr/local/bin/node\": ?\"v26[.]8[.]2"),
            run::toString
        );
    }

    @Test
    void theComplianceReportFindsTheVulnerabilitiesOfTheNodeTheImageRuns() {
        Execution run = ImageFixtures.execution(REPORT);
        assertTrue(run.matches("Open vulnerability: BIT-node-[0-9-]+ in pkg:generic/node@26[.]8[.]2"), run::toString);
    }

    // The verdict reads OSV and Docker Hub as they are today, so only its shape is asserted.
    @Test
    void theComplianceReportJudgesWhatTheBuiltImageHolds() {
        Execution run = ImageFixtures.execution(REPORT);
        assertEquals(0, run.status(), run::toString);
    }

    @Test
    void aFixedBasePackageNamesTheNewerReleaseOfTheBaseAsTheRepair() {
        Execution run = ImageFixtures.execution(REPORT);
        assertTrue(
            run.matches(
                "replace FROM node:26[.]8[.]2-alpine@sha256:"
                    + "ef24c5053d50fdc3e4e56eb4e7ddb7861874ab0fdc797046ba897581deb8e868 "
                    + "with FROM node:26[.][0-9.]+-alpine@sha256:[0-9a-f]{64}"
            ),
            run::toString
        );
    }

    @Test
    void theRepairRefusesAnUpgradeInsideTheDockerfile() {
        Execution run = ImageFixtures.execution(REPORT);
        assertTrue(run.matches("Upgrading packages inside the Dockerfile is refused"), run::toString);
    }

    @Test
    void listingTheBaseAndItsReleasesLeavesNoImageTheGateTagged() {
        assertTrue(
            ImageFixtures.imagesLeftAfter(REPORT).isEmpty(),
            () -> "images left behind: " + ImageFixtures.imagesLeftAfter(REPORT)
        );
    }

    @Test
    void aDockerfileThatUpgradesWhatItsBaseHoldsFails() {
        Execution run = ImageFixtures.execution(UPGRADE);
        assertEquals(1, run.status(), run::toString);
    }

    @Test
    void theRefusalNamesTheCommandAtItsLine() {
        Execution run = ImageFixtures.execution(UPGRADE);
        assertTrue(run.matches("Dockerfile:[0-9]+ runs `apk upgrade --no-cache`"), run::toString);
    }

    @Test
    void theRefusalNamesTheNewerBaseAsTheRepair() {
        Execution run = ImageFixtures.execution(UPGRADE);
        assertTrue(run.matches("move FROM to a newer release of the base image"), run::toString);
    }
}
