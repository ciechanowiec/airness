package eu.ciechanowiec.airness.it.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.ConsumerSteps;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.PomEdits;
import eu.ciechanowiec.airness.it.RepositoryFixtures;
import java.util.Optional;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

// Output a build writes to a path git ignores outside the build directory, as a compiled package writes its output.
// The editorconfig check reads the files git lists as committable, so that output is never read, whenever the
// build writes it, and a file git carries is still held to its .editorconfig.
@Tag("repository")
@ResourceLock("repository")
class IgnoredOutputTest {

    private static final String IGNORED_OUTPUT = "dist/notes[.]txt";
    private static final String COMMITTED = "Committed notes.   \n";

    @Test
    void theBuildWroteAnIgnoredFileWithTrailingWhitespace() {
        assertTrue(ConsumerSteps.anyLineMatches(Run.WRITTEN, " $"), "dist/notes.txt did not match / $/");
    }

    @Test
    void ignoredOutputTheBuildWritesIsNotReadOnTheFirstBuild() {
        assertEquals(0, Run.OUTPUT.status(), Run.OUTPUT::toString);
    }

    @Test
    void theCheckReadTheCommittableTree() {
        assertTrue(Run.OUTPUT.matches("Editorconfig read [1-9][0-9]* committable file"), Run.OUTPUT::toString);
    }

    @Test
    void theIgnoredOutputIsNamedNowhere() {
        assertFalse(Run.OUTPUT.matches(IGNORED_OUTPUT), Run.OUTPUT::toString);
    }

    @Test
    void aTrackedFileWithTrailingWhitespaceStillFails() {
        assertEquals(1, Run.TRACKED.status(), Run.TRACKED::toString);
    }

    @Test
    void theTrackedFileIsTheOffendingFile() {
        assertTrue(Run.TRACKED.matches("notes[.]txt.*trim_trailing_whitespace"), Run.TRACKED::toString);
    }

    @Test
    void theIgnoredOutputStaysUnreadBesideIt() {
        assertFalse(Run.TRACKED.matches(IGNORED_OUTPUT), Run.TRACKED::toString);
    }

    /**
     * The builds every test reads, with the output the first one wrote, run once and in this order when the first
     * test reaches them.
     */
    private static final class Run {

        private static final Consumer CONSUMER = Consumer.copy("ignored-output")
            .edit("pom.xml", RepositoryFixtures.appended("ignored-output-build.xml"))
            .edit("pom.xml", pom -> PomEdits.declareProperty(pom, "maven-antrun-plugin.version", "3.2.0"));
        private static final Execution OUTPUT = CONSUMER.maven("ignored_output", "clean", "verify");
        private static final Optional<String> WRITTEN = CONSUMER.read("dist/notes.txt");
        private static final Execution TRACKED = CONSUMER.write("notes.txt", COMMITTED).git("add", "notes.txt")
            .maven("ignored_tracked", "clean", "package");
    }
}
