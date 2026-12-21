package eu.ciechanowiec.airness.it.spring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("spring")
@ResourceLock("spring")
class SpringUnusedClassesTest {

    private static final String LEFTOVER = """
        package org.sample;

        /**
         * A greeting the application no longer answers with.
         */
        public final class Leftover {

            /**
             * Greets one name.
             *
             * @param name the name to greet
             * @return the greeting
             */
            public String greet(String name) {
                return "hi " + name;
            }
        }
        """;

    private static final String LEFTOVER_TEST = """
        package org.sample;

        import static org.junit.jupiter.api.Assertions.assertEquals;

        import org.junit.jupiter.api.Test;

        class LeftoverTest {

            @Test
            void greetsByName() {
                assertEquals("hi Ada", new Leftover().greet("Ada"));
            }
        }
        """;

    @Test
    void aProductionClassOnlyATestReachesFails() {
        assertEquals(1, Run.VERIFY.status(), Run.VERIFY::toString);
    }

    @Test
    void theFailureNamesTheClassNoProductionEntryPointReaches() {
        assertTrue(Run.VERIFY.matches("org[.]sample[.]Leftover"), Run.VERIFY::toString);
    }

    /**
     * The full verification of a copy of the spring consumer that carries a class an edit left behind, which only
     * its old test still runs, run once, when the first test reaches it. The application declares no public
     * interface, so being public keeps the class no more than the test does.
     */
    private static final class Run {

        private static final Consumer CONSUMER = SpringBuildFixtures.copy("spring-leftover")
            .write("src/main/java/org/sample/Leftover.java", LEFTOVER)
            .write("src/test/java/org/sample/LeftoverTest.java", LEFTOVER_TEST);
        private static final Execution VERIFY = CONSUMER.maven("spring_leftover", "clean", "verify");
    }
}
