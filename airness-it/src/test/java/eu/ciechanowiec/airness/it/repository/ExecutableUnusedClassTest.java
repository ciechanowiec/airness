package eu.ciechanowiec.airness.it.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.RepositoryFixtures;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

// A module whose archive names a main class is an application: what java -jar starts is its one entry, so a public
// class the launcher never reaches is left behind, while the same class in a library is part of its interface.
@Tag("repository")
@ResourceLock("repository")
class ExecutableUnusedClassTest {

    private static final String COMPILE = "compile";
    private static final String UNUSED_CLASSES = "airness:unused-classes";

    private static final String LAUNCHER = """
        package org.sample;

        /**
         * Starts the consumer from the command line.
         */
        public final class Launcher {

            private Launcher() {
            }

            /**
             * Names the thread the consumer runs on.
             *
             * @param arguments the command-line arguments, which the consumer reads none of
             */
            public static void main(String[] arguments) {
                Thread.currentThread().setName("consumer");
            }
        }
        """;

    @Test
    void aPublicClassOfALibraryIsItsInterface() {
        assertEquals(0, Run.LIBRARY.status(), Run.LIBRARY::toString);
    }

    @Test
    void aModuleWithoutAMainClassIsJudgedAsALibrary() {
        assertTrue(Run.LIBRARY.matches("Unused classes judged as a library"), Run.LIBRARY::toString);
    }

    @Test
    void anExecutableJarIsJudgedAsAnApplication() {
        assertEquals(1, Run.APPLICATION.status(), Run.APPLICATION::toString);
    }

    @Test
    void thePublicClassTheLauncherNeverReachesIsNamed() {
        assertTrue(Run.APPLICATION.matches("org[.]sample[.]Example"), Run.APPLICATION::toString);
    }

    @Test
    void theLauncherTheManifestNamesIsAnEntryPoint() {
        assertFalse(Run.APPLICATION.matches("org[.]sample[.]Launcher"), Run.APPLICATION::toString);
    }

    /**
     * The builds every test reads, run once and in this order when the first test reaches them.
     */
    private static final class Run {

        private static final Consumer CONSUMER = Consumer.copy("executable-unused")
            .write("src/main/java/org/sample/Launcher.java", LAUNCHER);
        private static final Execution LIBRARY = CONSUMER.maven("executable_library", COMPILE, UNUSED_CLASSES);
        private static final Execution APPLICATION = CONSUMER
            .edit("pom.xml", RepositoryFixtures.appended("executable-shade.xml.fixture"))
            .maven("executable_application", COMPILE, UNUSED_CLASSES);
    }
}
