package eu.ciechanowiec.airness.it.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

// An ignored directory the build registers as a test resource only in generate-test-resources is outside the
// preflight at the start of the build, and the check that runs before the tests names its file.
@Tag("repository")
@ResourceLock("repository")
class LateTestResourceInputsTest {

    @Test
    void anUnrelatedIgnoredDirectoryIsInitiallyOutsideScope() {
        assertEquals(0, Run.BEFORE.status(), Run.BEFORE::toString);
    }

    @Test
    void laterResourceRegistrationIsCheckedBeforeTests() {
        assertEquals(1, Run.AFTER.status(), Run.AFTER::toString);
    }

    @Test
    void newlyRegisteredResourceIsNamed() {
        assertTrue(Run.AFTER.matches("late/build/value[.]txt"), Run.AFTER::toString);
    }

    /**
     * The builds every test reads, run once and in this order when the first test reaches them.
     */
    private static final class Run {

        private static final Consumer CONSUMER = LateBuildInputFixtures.consumer(
            "test", "generate-test-resources", "add-test-resource"
        );
        private static final Execution BEFORE = CONSUMER.maven("inputs_late_before_test", "validate");
        private static final Execution AFTER = CONSUMER.maven("inputs_late_after_test", "process-test-resources");
    }
}
