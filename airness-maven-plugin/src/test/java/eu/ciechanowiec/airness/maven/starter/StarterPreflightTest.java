package eu.ciechanowiec.airness.maven.starter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * What airness:new asks of the machine before it writes a file, so a missing Git identity or interpreter fails the
 * goal at once rather than after the install, with a directory left behind.
 */
class StarterPreflightTest {

    private static final List<String> AUTHOR = List.of("git", "var", "GIT_AUTHOR_IDENT");
    private static final List<String> COMMITTER = List.of("git", "var", "GIT_COMMITTER_IDENT");
    private static final List<String> PYTHON = List.of("python3", "--version");

    private static Function<List<String>, Optional<String>> refusing(Map<List<String>, String> reasons) {
        return command -> Optional.ofNullable(reasons.get(command));
    }

    @Test
    void namesAMissingAuthorAndCommitterWithTheirRemedy() {
        List<String> problems = StarterPreflight.problems(
            false, refusing(Map.of(AUTHOR, "Author identity unknown", COMMITTER, "Committer identity unknown"))
        );
        assertEquals(
            List.of(
                "Git knows no author for the commit airness:new ends with: Author identity unknown. Set user.name and"
                    + " user.email with git config --global, or GIT_AUTHOR_NAME and GIT_AUTHOR_EMAIL.",
                "Git knows no committer for the commit airness:new ends with: Committer identity unknown. Set"
                    + " user.name and user.email with git config --global, or GIT_COMMITTER_NAME and"
                    + " GIT_COMMITTER_EMAIL."
            ),
            problems
        );
    }

    @Test
    void asksForPythonOnlyForASnapshotHarness() {
        Function<List<String>, Optional<String>> noPython = refusing(Map.of(PYTHON, "python3: not found"));
        assertEquals(List.of(), StarterPreflight.problems(false, noPython), "a released harness installs from npm");
        assertEquals(
            List.of(
                "A SNAPSHOT harness serves its npm packages to the first install from a local registry that runs on"
                    + " python3, which did not run: python3: not found. Install Python 3, or make the application"
                    + " with a released harness."
            ),
            StarterPreflight.problems(true, noPython)
        );
        assertEquals(List.of(), StarterPreflight.problems(true, refusing(Map.of())), "a ready machine passes");
    }

    @Test
    void readsWhyARealCommandFails(@TempDir Path directory) {
        assertEquals(
            Optional.of("no identity"),
            StarterPreflight.refusal(directory, List.of("sh", "-c", "echo seen; echo no identity >&2; exit 128"))
        );
        assertEquals(
            Optional.of("sh -c exit 3 exited with 3"), StarterPreflight.refusal(
                directory, List.of("sh", "-c", "exit 3")
            )
        );
        assertEquals(Optional.empty(), StarterPreflight.refusal(directory, List.of("sh", "-c", "exit 0")));
        assertEquals(
            Optional.of(true),
            StarterPreflight.refusal(directory, List.of("airness-no-such-command"))
                .map(reason -> reason.startsWith("airness-no-such-command could not start: "))
        );
    }

    @Test
    void stopsACommandThatDoesNotAnswer(@TempDir Path directory) {
        assertEquals(
            Optional.of("sleep 10 did not finish within 50 ms"),
            StarterPreflight.refusal(directory, List.of("sleep", "10"), Duration.ofMillis(50))
        );
    }

    @Test
    void keepsAnInterruptAndSaysItCameFirst(@TempDir Path directory) {
        Thread.currentThread().interrupt();
        try {
            assertEquals(
                Optional.of("interrupted while running sleep 10"),
                StarterPreflight.refusal(directory, List.of("sleep", "10"))
            );
        } finally {
            assertTrue(Thread.interrupted(), "the interrupt is kept for the caller");
        }
    }
}
