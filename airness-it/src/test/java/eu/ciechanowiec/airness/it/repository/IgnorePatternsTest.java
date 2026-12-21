package eu.ciechanowiec.airness.it.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

// An ignore line that repeats a declaration git already applies is named, whether it repeats a managed line of its
// own file or an un-anchored line of the .gitignore above it, and a managed line or an anchored one never is. A
// negation beneath an excluded directory is named too, and one beneath the managed .vscode contents is not.
@Tag("repository")
@ResourceLock("repository")
class IgnorePatternsTest {

    private static final String IGNORE_PATTERNS = "airness:ignore-patterns";

    private static final String PROJECT_LINES = """

        # Build output
        target/
        !target/keep.txt
        !.vscode/settings.json
        """;

    private static final String MODULE_LINES = """
        *.log
        /target
        """;

    @Test
    void theManagedBlocksAloneRepeatNothing() {
        assertEquals(0, Run.CONFORMING.status(), Run.CONFORMING::toString);
    }

    @Test
    void theCheckReadTheIgnoreFiles() {
        assertTrue(Run.CONFORMING.matches("Ignore patterns read [1-9][0-9]* ignore file"), Run.CONFORMING::toString);
    }

    @Test
    void aRepeatedPatternFailsTheCheck() {
        assertEquals(1, Run.REPEATING.status(), Run.REPEATING::toString);
    }

    @Test
    void aProjectLineRepeatingAManagedOneNamesBoth() {
        assertTrue(
            Run.REPEATING.matches(
                "[.]gitignore:[0-9]+: target/ - repeats [.]gitignore:[0-9]+ in the Airness managed generic block"
                    + " and no line"
            ),
            Run.REPEATING::toString
        );
    }

    @Test
    void aNestedUnAnchoredRepeatNamesTheFileAbove() {
        assertTrue(
            Run.REPEATING.matches(
                "module/[.]gitignore:1: [*][.]log - repeats [.]gitignore:[0-9]+ in the Airness managed generic block,"
                    + " an "
            ),
            Run.REPEATING::toString
        );
    }

    @Test
    void anAnchoredNestedLineIsItsOwnPattern() {
        assertFalse(Run.REPEATING.matches("module/[.]gitignore:2"), Run.REPEATING::toString);
    }

    @Test
    void aNegationBeneathAnExcludedDirectoryIsNamed() {
        assertTrue(
            Run.REPEATING.matches(
                "[.]gitignore:[0-9]+: !target/keep[.]txt - [.]gitignore:[0-9]+ excludes the directory target,"
                    + " and git never"
            ),
            Run.REPEATING::toString
        );
    }

    @Test
    void theManagedVscodeContentsLeaveANegationWorking() {
        assertFalse(Run.REPEATING.matches("!.vscode/settings[.]json - "), Run.REPEATING::toString);
    }

    /**
     * The builds every test reads, run once and in this order when the first test reaches them.
     */
    private static final class Run {

        private static final Consumer CONSUMER = Consumer.copy("ignore-patterns");
        private static final Execution CONFORMING = CONSUMER.maven("ignore_conforming", IGNORE_PATTERNS);
        private static final Execution REPEATING = CONSUMER.edit(".gitignore", ignore -> ignore + PROJECT_LINES)
            .write("module/.gitignore", MODULE_LINES).maven("ignore_repeating", IGNORE_PATTERNS);
    }
}
