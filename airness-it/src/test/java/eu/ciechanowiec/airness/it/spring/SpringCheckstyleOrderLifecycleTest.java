package eu.ciechanowiec.airness.it.spring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("spring")
@ResourceLock("spring")
class SpringCheckstyleOrderLifecycleTest {

    @Test
    void springCheckstyleOrderFailsEnforcement() {
        assertEquals(1, Run.EXTENDED.status(), Run.EXTENDED::toString);
    }

    @Test
    void springCheckstyleOrderReportsItsIntendedSourceViolation() {
        assertTrue(Run.EXTENDED.matches("Empty lines before a closing brace are not allowed"), Run.EXTENDED::toString);
    }

    @Test
    void springCheckstyleOrderStopsBeforeQodanaStarts() {
        assertFalse(Run.EXTENDED.matches("airness:[^ ]+:qodana [(]airness-qodana[)]"), Run.EXTENDED::toString);
    }

    /**
     * The Extended build of a copy of the spring consumer whose context test breaks one formatting rule, run once,
     * when the first test reaches it. The startup evidence must pass before the formatting violation is reached.
     */
    private static final class Run {

        private static final Consumer CONSUMER = SpringBuildFixtures.copy("spring-static-failure").edit(
            "src/test/java/org/sample/ContextTest.java", test -> test.replaceFirst("\n}\n$", "\n\n}\n")
        );
        private static final Execution EXTENDED = CONSUMER.maven(
            "spring_checkstyle_order", "clean", "verify", "-Pextended"
        );
    }
}
