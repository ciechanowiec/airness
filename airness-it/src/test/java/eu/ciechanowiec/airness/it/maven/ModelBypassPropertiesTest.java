package eu.ciechanowiec.airness.it.maven;

import static eu.ciechanowiec.airness.it.maven.ModelPolicyFixtures.POM;
import static eu.ciechanowiec.airness.it.maven.ModelPolicyFixtures.SETTINGS;
import static eu.ciechanowiec.airness.it.maven.ModelPolicyFixtures.SKIP_TESTS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

/**
 * A property a bound goal reads in place of an unconfigured parameter is refused like the skip flags, since Maven
 * fills the parameter from it without the plugin ever being declared.
 */
@Tag("maven")
@ResourceLock("maven")
class ModelBypassPropertiesTest {

    @Test
    void aCommandLineTestSkipRemainsAvailable() {
        assertEquals(0, Run.CLI_SKIP.status(), Run.CLI_SKIP::toString);
    }

    @Test
    void committedSkipTestsCannotBypassPreflight() {
        assertEquals(1, Run.SKIP.status(), Run.SKIP::toString);
    }

    @Test
    void committedSkipTestsIsIdentified() {
        assertTrue(Run.SKIP.matches("Remove child property skipTests"), Run.SKIP::toString);
    }

    @Test
    void committedTestCannotBypassPreflight() {
        assertEquals(1, Run.TEST.status(), Run.TEST::toString);
    }

    @Test
    void committedTestIsIdentified() {
        assertTrue(Run.TEST.matches("Remove child property test"), Run.TEST::toString);
    }

    @Test
    void committedMavenTestFailureIgnoreCannotBypassPreflight() {
        assertEquals(1, Run.FAILURE_IGNORE.status(), Run.FAILURE_IGNORE::toString);
    }

    @Test
    void committedMavenTestFailureIgnoreIsIdentified() {
        assertTrue(
            Run.FAILURE_IGNORE.matches("Remove child property maven.test.failure.ignore"), Run.FAILURE_IGNORE::toString
        );
    }

    @Test
    void committedCheckstyleMaxAllowedViolationsCannotBypassPreflight() {
        assertEquals(1, Run.VIOLATIONS.status(), Run.VIOLATIONS::toString);
    }

    @Test
    void committedCheckstyleMaxAllowedViolationsIsIdentified() {
        assertTrue(
            Run.VIOLATIONS.matches("Remove child property checkstyle.maxAllowedViolations"), Run.VIOLATIONS::toString
        );
    }

    /**
     * The builds every test reads, each from the consumer's own project file, run once, when the first test reaches
     * them.
     */
    private static final class Run {

        private static final Execution CLI_SKIP = ModelPolicyFixtures.consumer()
            .write(POM, ModelPolicyFixtures.original())
            .maven("model_cli_skip", SETTINGS, SKIP_TESTS);
        private static final Execution SKIP = committed("skipTests", "model_skipTests");
        private static final Execution TEST = committed("test", "model_test");
        private static final Execution FAILURE_IGNORE = committed(
            "maven.test.failure.ignore", "model_maven.test.failure.ignore"
        );
        private static final Execution VIOLATIONS = committed(
            "checkstyle.maxAllowedViolations", "model_checkstyle.maxAllowedViolations"
        );

        private static Execution committed(String property, String id) {
            String pom = ModelPolicyFixtures.withFirstProperty(ModelPolicyFixtures.original(), property, "true");
            return ModelPolicyFixtures.consumer().write(POM, pom).maven(id, SETTINGS, SKIP_TESTS);
        }
    }
}
