package eu.ciechanowiec.airness.it.spring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("spring")
@ResourceLock("spring")
class SpringBeanNamesTest {

    private static final String FEATURE = "FEATURE";

    private static final String FEATURE_PACKAGE = """
        /**
         * A feature contributing one component to the collision fixture.
         */
        @NullMarked
        package org.sample.FEATURE;

        import org.jspecify.annotations.NullMarked;
        """;

    private static final String NUMBERING = """
        package org.sample.FEATURE;

        import org.springframework.stereotype.Component;

        /**
         * A component whose simple name collides with the other feature's component.
         */
        @Component
        public final class Numbering {
        }
        """;

    @Test
    void collidingComponentNamesFailTheRealContextTest() {
        assertEquals(1, Run.COLLISION.status(), Run.COLLISION::toString);
    }

    @Test
    void theRealContextNamesBothCollidingBeanDefinitions() {
        assertTrue(
            Run.COLLISION.matches("ConflictingBeanDefinitionException.*bean name 'numbering'"), Run.COLLISION::toString
        );
    }

    /**
     * The tests of a copy of the spring consumer with two features whose components share a simple name, run once,
     * when the first test reaches them. Both compile and every source analyzer accepts them, so the production
     * context is the one authority on the collision.
     */
    private static final class Run {

        private static final Execution COLLISION = collision().maven("spring_collision", "clean", "test");

        private static Consumer collision() {
            Consumer consumer = SpringBuildFixtures.copy("spring-collision");
            for (String feature : List.of("one", "two")) {
                String sources = "src/main/java/org/sample/" + feature + "/";
                consumer.write(sources + "package-info.java", FEATURE_PACKAGE.replace(FEATURE, feature))
                    .write(sources + "Numbering.java", NUMBERING.replace(FEATURE, feature));
            }
            return consumer;
        }
    }
}
