package eu.ciechanowiec.airness.it.analysis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

// javac refuses a class in a package a platform module exports, and compiles one into a package the module keeps to
// itself. The JVM then never loads it from the class path, so the copy ships and the platform's own class runs in its
// place: the compiler is the only point at which the shadow can be seen.
@Tag("analysis")
@ResourceLock("analysis")
class PlatformShadowingTest {

    private static final String NET = """
        package sun.nio.ch;

        /**
         * A copy of a class the platform keeps in a package it does not export.
         */
        public final class Net {

            private Net() {
            }
        }
        """;

    @Test
    void aClassShadowingAPlatformClassFailsCompilation() {
        assertEquals(1, Run.SHADOWING.status(), Run.SHADOWING::toString);
    }

    @Test
    void theShadowingClassIsNamed() {
        assertTrue(Run.SHADOWING.matches("Net[.]java:.*BootclasspathShadowing"), Run.SHADOWING::toString);
    }

    /**
     * The build every test reads, run once, when the first test reaches it.
     */
    private static final class Run {

        private static final Consumer CONSUMER = Consumer.copy("platform-shadowing")
            .write("src/main/java/sun/nio/ch/Net.java", NET);
        private static final Execution SHADOWING = CONSUMER.maven("platform_shadowing", "clean", "compiler:compile");
    }
}
