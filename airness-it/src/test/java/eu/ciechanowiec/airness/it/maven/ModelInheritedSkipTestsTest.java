package eu.ciechanowiec.airness.it.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("maven")
@ResourceLock("maven")
class ModelInheritedSkipTestsTest {

    @Test
    void inheritedSkipTestsIsRefusedOutsideTheReactor() {
        assertEquals(1, Run.SKIP.status(), Run.SKIP::toString);
    }

    @Test
    void theOffendingParentPomIsIdentified() {
        assertTrue(Run.SKIP.matches("company-parent/pom[.]xml"), Run.SKIP::toString);
    }

    /**
     * The build every test reads, run once, when the first test reaches it.
     */
    private static final class Run {

        private static final Execution SKIP = ModelPolicyFixtures.inheriting("skipTests", "true").maven(
            "parent_skipTests", ModelPolicyFixtures.SETTINGS, ModelPolicyFixtures.SKIP_TESTS
        );
    }
}
