package eu.ciechanowiec.airness.it.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.PomEdits;
import eu.ciechanowiec.airness.it.RepositoryFixtures;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

// A tracked file a build changes after the lifecycle took its snapshot of the tree fails verification.
@Tag("repository")
@ResourceLock("repository")
class TreeStateTest {

    @Test
    void aMutationAfterTheSameLifecycleSnapshotFailsVerification() {
        assertEquals(1, Run.MUTATION.status(), Run.MUTATION::toString);
    }

    @Test
    void theChangedTrackedFileIsNamed() {
        assertTrue(
            Run.MUTATION.matches(
                "Committable files changed during the build|working tree content differs|AGENTS[.]md"
            ),
            Run.MUTATION::toString
        );
    }

    /**
     * The build every test reads, run once, when the first test reaches it.
     */
    private static final class Run {

        private static final Consumer CONSUMER = Consumer.copy("tree-state")
            .edit("pom.xml", RepositoryFixtures.appended("tree-drift-profiles.xml"))
            .edit("pom.xml", pom -> PomEdits.declareProperty(pom, "maven-antrun-plugin.version", "3.2.0"));
        private static final Execution MUTATION = CONSUMER.maven("tree_mutation", "clean", "verify", "-Ptree-drift");
    }
}
