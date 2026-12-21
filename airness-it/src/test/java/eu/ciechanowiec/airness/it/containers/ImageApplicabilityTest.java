package eu.ciechanowiec.airness.it.containers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.ConsumerSteps;
import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("containers")
@ResourceLock("containers")
class ImageApplicabilityTest {

    private static final String UNBUILT = "image_unbuilt";
    private static final String ABSENT = "image_absent";
    private static final String MEMBER = "image_member";

    @Test
    void aDockerfileThatCannotBuildFails() {
        Execution run = ImageFixtures.execution(UNBUILT);
        assertEquals(1, run.status(), run::toString);
    }

    @Test
    void theGateSaysTheImageDoesNotBuild() {
        Execution run = ImageFixtures.execution(UNBUILT);
        assertTrue(
            run.matches("Dockerfile: the image does not build from the node project.s directory"), run::toString
        );
    }

    @Test
    void aNodeProjectWithoutADockerfileCompletesTheGate() {
        Execution run = ImageFixtures.execution(ABSENT);
        assertEquals(0, run.status(), run::toString);
    }

    @Test
    void theGateDoesNotApplyWithoutADockerfile() {
        Execution run = ImageFixtures.execution(ABSENT);
        assertTrue(run.matches("Node gate image in [.] not applicable"), run::toString);
    }

    @Test
    void aWorkspaceMembersImageBuildsFromTheNodeProjectsDirectory() {
        Execution run = ImageFixtures.execution(MEMBER);
        assertEquals(0, run.status(), run::toString);
    }

    @Test
    void theMembersDockerfileCopiesTheWorkspaceFileFromTheProjectsRoot() {
        Execution run = ImageFixtures.execution(MEMBER);
        assertTrue(ConsumerSteps.anyLineMatches(ImageFixtures.memberLog(), "COPY pnpm-workspace.yaml"), run::toString);
    }

    @Test
    void theGateRemovesTheMembersImageOnceItPasses() {
        assertTrue(
            ImageFixtures.imagesLeftAfter(MEMBER).isEmpty(),
            () -> "images left behind: " + ImageFixtures.imagesLeftAfter(MEMBER)
        );
    }
}
