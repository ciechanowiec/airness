package eu.ciechanowiec.airness.it.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.Harness;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("maven")
@ResourceLock("maven")
class ModelInheritedVersionTest {

    @Test
    void inheritedAirnessVersionIsRefusedOutsideTheReactor() {
        assertEquals(1, Run.VERSION.status(), Run.VERSION::toString);
    }

    @Test
    void theOffendingParentPomIsIdentified() {
        assertTrue(Run.VERSION.matches("company-parent/pom[.]xml"), Run.VERSION::toString);
    }

    /**
     * The build every test reads, run once, when the first test reaches it.
     */
    private static final class Run {

        private static final Execution VERSION = ModelPolicyFixtures.inheriting("airness.version", Harness.version())
            .maven("parent_airness.version", ModelPolicyFixtures.SETTINGS, ModelPolicyFixtures.SKIP_TESTS);
    }
}
