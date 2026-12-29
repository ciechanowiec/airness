package eu.ciechanowiec.airness.it.containers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Execution;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("containers")
@ResourceLock("containers")
class ImageRefusalTest {

    private static final String ROOT = "image_root";
    private static final String READONLY = "image_readonly";
    private static final String VOLUME = "image_volume";
    private static final String SCANNED = "image_scanned";
    private static final String UNCACHED = "image_uncached";
    private static final String UNMIGRATED = "image_unmigrated";

    @Test
    void anImageThatServesItsGitRepositoryFails() {
        Execution run = ImageFixtures.execution(SCANNED);
        assertEquals(1, run.status(), run::toString);
    }

    @Test
    void theScanNamesTheTemplateTheAddressAndTheExemption() {
        Execution run = ImageFixtures.execution(SCANNED);
        assertTrue(
            run.matches(
                "git-config matched http://127[.]0[.]0[.]1:3000/[.]git/config: .*\"git-config /[.]git/config\" }"
                    + " under airness[.]scanExemptions"
            ),
            run::toString
        );
    }

    @Test
    void aScannedImageLeavesNoImageBehind() {
        assertEquals(List.of(), ImageFixtures.imagesLeftAfter(SCANNED));
    }

    @Test
    void aMatchTheProjectExemptsWithAReasonPasses() {
        Execution run = ImageFixtures.execution("image_exempted");
        assertEquals(0, run.status(), run::toString);
    }

    @Test
    void anImageThatRunsAsRootFails() {
        Execution run = ImageFixtures.execution(ROOT);
        assertEquals(1, run.status(), run::toString);
    }

    @Test
    void theGateSaysTheImageRunsAsRoot() {
        Execution run = ImageFixtures.execution(ROOT);
        assertTrue(
            run.matches(
                "Dockerfile: the image runs as root, because neither its final stage nor its base image sets USER"
            ),
            run::toString
        );
    }

    @Test
    void theGateRemovesTheImageThatRunsAsRoot() {
        assertTrue(
            ImageFixtures.imagesLeftAfter(ROOT).isEmpty(),
            () -> "images left behind: " + ImageFixtures.imagesLeftAfter(ROOT)
        );
    }

    @Test
    void anImageThatWritesToItsReadOnlyRootFilesystemFails() {
        Execution run = ImageFixtures.execution(READONLY);
        assertEquals(1, run.status(), run::toString);
    }

    @Test
    void theFailureNamesAVolumeAsTheRepair() {
        Execution run = ImageFixtures.execution(READONLY);
        assertTrue(run.matches("declare each other path the application writes with VOLUME"), run::toString);
    }

    @Test
    void anImageThatWritesOnlyToTheVolumeItDeclaresPasses() {
        Execution run = ImageFixtures.execution(VOLUME);
        assertEquals(0, run.status(), run::toString);
    }

    @Test
    void theGateRemovesTheImageWhoseVolumeItWrote() {
        assertTrue(
            ImageFixtures.imagesLeftAfter(VOLUME).isEmpty(),
            () -> "images left behind: " + ImageFixtures.imagesLeftAfter(VOLUME)
        );
    }

    @Test
    void anImageWhoseAnswerDeclaresNoCachingFails() {
        Execution run = ImageFixtures.execution(UNCACHED);
        assertEquals(1, run.status(), run::toString);
    }

    @Test
    void theGateNamesThePathWhoseAnswerDeclaresNoCaching() {
        Execution run = ImageFixtures.execution(UNCACHED);
        assertTrue(run.matches("GET /: cache-control must be declared"), run::toString);
    }

    @Test
    void theGateRemovesTheImageWhoseAnswerDeclaresNoCaching() {
        assertTrue(
            ImageFixtures.imagesLeftAfter(UNCACHED).isEmpty(),
            () -> "images left behind: " + ImageFixtures.imagesLeftAfter(UNCACHED)
        );
    }

    @Test
    void anImageThatLeavesAnEmptyDatabaseWithoutItsSchemaFails() {
        Execution run = ImageFixtures.execution(UNMIGRATED);
        assertEquals(1, run.status(), run::toString);
    }

    @Test
    void theGateNamesThePathThatAnswered500() {
        Execution run = ImageFixtures.execution(UNMIGRATED);
        assertTrue(run.matches("GET / answered 500"), run::toString);
    }

    @Test
    void theFailureShowsTheContainersLog() {
        Execution run = ImageFixtures.execution(UNMIGRATED);
        assertTrue(run.matches("relation \"greeting\" does not exist"), run::toString);
    }

    @Test
    void theGateRemovesTheImageItBuiltOnceTheImageFails() {
        assertTrue(
            ImageFixtures.imagesLeftAfter(UNMIGRATED).isEmpty(),
            () -> "images left behind: " + ImageFixtures.imagesLeftAfter(UNMIGRATED)
        );
    }
}
