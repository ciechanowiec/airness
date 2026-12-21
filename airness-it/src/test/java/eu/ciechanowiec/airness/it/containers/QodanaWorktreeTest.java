package eu.ciechanowiec.airness.it.containers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

// A worktree made by git worktree add keeps its history in the main clone, and Qodana refused one mounted alone. It
// now mounts the clone's Git directories beside the worktree, so a worktree reads as the clone does.
@Tag("containers")
@ResourceLock("containers")
class QodanaWorktreeTest {

    @Test
    void qodanaInspectsALinkedWorktreeAndReportsItsFindings() {
        Execution run = QodanaFixtures.worktree();
        assertEquals(1, run.status(), run::toString);
    }

    @Test
    void qodanaPlacesTheFindingsInTheWorktree() {
        Execution run = QodanaFixtures.worktree();
        assertTrue(
            run.findings().has(
                "qodana", "src/main/java/org/sample/IncompleteDispatch.java:26", "^SwitchStatementsWithoutDefault "
            ),
            run.findings()::toString
        );
    }

    @Test
    void qodanaNoLongerAsksForAStandaloneClone() {
        Execution run = QodanaFixtures.worktree();
        assertFalse(run.matches("standalone clone"), run::toString);
    }
}
