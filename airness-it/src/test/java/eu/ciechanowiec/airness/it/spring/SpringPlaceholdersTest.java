package eu.ciechanowiec.airness.it.spring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("spring")
@ResourceLock("spring")
class SpringPlaceholdersTest {

    private static final String SETTINGS = """
        example:
          zone: UTC
        """;

    private static final String CLOCK = """
        package org.sample;

        import org.springframework.beans.factory.annotation.Value;
        import org.springframework.stereotype.Component;

        /**
         * A component reading one key the base file declares and one it does not.
         */
        @Component
        public class Clock {

            private final String zone;
            private final String greeting;

            /**
             * Reads the keys.
             *
             * @param zone     the zone the base file declares
             * @param greeting the greeting nothing declares
             */
            public Clock(@Value("${example.zone}") String zone, @Value("${example.greeting}") String greeting) {
                this.zone = zone;
                this.greeting = greeting;
            }
        }
        """;

    @Test
    void aPlaceholderTheBaseConfigurationDoesNotDeclareFailsTheConfigurationGoal() {
        assertEquals(1, Run.PLACEHOLDER.status(), Run.PLACEHOLDER::toString);
    }

    @Test
    void theOffenceNamesTheUndeclaredKeyAlone() {
        assertTrue(
            Run.PLACEHOLDER.matches("Clock.java: line 21: the placeholder reads example.greeting"),
            Run.PLACEHOLDER::toString
        );
    }

    /**
     * The configuration goal over a copy of the spring consumer whose component reads one key the base file declares
     * and one it does not, run once, when the first test reaches it. The test profile satisfies a placeholder in
     * every test, so a key it alone declares ships missing.
     */
    private static final class Run {

        private static final Execution PLACEHOLDER = SpringBuildFixtures.copy("spring-placeholder")
            .write("src/main/resources/application.yml", SETTINGS).write("src/main/java/org/sample/Clock.java", CLOCK)
            .git("add", "--all").maven("spring_placeholder", "airness:spring-configuration");
    }
}
