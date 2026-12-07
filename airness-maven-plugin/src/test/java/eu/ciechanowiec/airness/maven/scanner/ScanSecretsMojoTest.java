package eu.ciechanowiec.airness.maven.scanner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.maven.FixtureGit;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.stream.IntStream;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ScanSecretsMojoTest {

    private static final String IMAGE = "scanner:test";

    @Test
    @SneakyThrows
    void disablesInlineSecretExemptions(
        @TempDir Path directory
    ) {
        List<String> command = ScanSecretsMojo.dockerCommand(HistoryMount.of(directory), IMAGE, true);

        assertEquals(
            1, Collections.frequency(command, "--ignore-gitleaks-allow"),
            "inline comments must not bypass the governed exception configuration"
        );
    }

    @Test
    @SneakyThrows
    void selectsTheGovernedExceptionConfiguration(
        @TempDir Path directory
    ) {
        List<String> command = ScanSecretsMojo.dockerCommand(HistoryMount.of(directory), IMAGE, true);

        assertEquals(
            "/repo/.gitleaks.toml", command.get(command.indexOf("--config") + 1),
            "documented fixture exceptions still come from the repository configuration"
        );
    }

    @Test
    @SneakyThrows
    void keepsCredentialsOutOfScannerOutput(
        @TempDir Path directory
    ) {
        List<String> command = ScanSecretsMojo.dockerCommand(HistoryMount.of(directory), IMAGE, true);

        assertTrue(command.contains("--redact"), "reported findings must not expose the credential");
    }

    @Test
    @SneakyThrows
    void givesFindingsAnExitCodeNoGitleaksFailureUses(@TempDir Path directory) {
        List<String> command = ScanSecretsMojo.dockerCommand(HistoryMount.of(directory), IMAGE, true);

        assertEquals(
            "99", command.get(command.indexOf("--exit-code") + 1),
            "gitleaks exits with 1 for findings by default and for every failure alike"
        );
        assertEquals(99, new ScanSecretsMojo().findingsCode(), "the code the command sets is the one read back");
    }

    @Test
    @SneakyThrows
    void mountsTheRepositoryReadOnly(
        @TempDir Path directory
    ) {
        List<String> command = ScanSecretsMojo.dockerCommand(HistoryMount.of(directory), IMAGE, true);

        assertEquals(
            directory + ":/repo:ro", command.get(command.indexOf("-v") + 1),
            "the scanner must not change the repository it verifies"
        );
    }

    @Test
    @SneakyThrows
    void scansALinkedWorktreeWhereItsPointersLeadAndReadsOnlyIt(@TempDir Path directory) {
        Path clone = Files.createDirectories(directory.resolve("clone")).toRealPath();
        FixtureGit.run(clone, "init", "--quiet");
        Files.writeString(clone.resolve("file.txt"), "content\n");
        FixtureGit.run(clone, "add", ".");
        FixtureGit.run(
            clone, "-c", "user.name=Fixture", "-c", "user.email=fixture@example.invalid", "-c", "commit.gpgsign=false",
            "commit", "--quiet", "--no-verify", "--message", "test: record a fixture"
        );
        Path worktree = clone.resolveSibling("second");
        FixtureGit.run(clone, "worktree", "add", "--quiet", "--detach", worktree.toString());

        List<String> command = ScanSecretsMojo.dockerCommand(HistoryMount.of(worktree), IMAGE, true);

        assertTrue(command.contains(worktree + ":" + worktree + ":ro"), "the worktree at the path it is known by");
        assertTrue(
            command.contains(clone.resolve(".git") + ":" + clone.resolve(".git") + ":ro"),
            "the clone's history at the path the worktree's pointer names"
        );
        assertEquals(worktree.toString(), command.get(command.indexOf(IMAGE) + 2), "the worktree is scanned");
        assertEquals(worktree + "/.gitleaks.toml", command.get(command.indexOf("--config") + 1));
        assertTrue(
            IntStream.range(0, command.size()).filter(index -> "-v".equals(command.get(index)))
                .allMatch(index -> command.get(index + 1).endsWith(":ro")),
            "the scanner must not change the clone it reads through the worktree"
        );
    }

    @Test
    @SneakyThrows
    void scansTheHistoryOfTheCheckedOutCommitRatherThanEveryFetchedBranch(@TempDir Path directory) {
        List<String> command = ScanSecretsMojo.dockerCommand(HistoryMount.of(directory), IMAGE, true);

        assertEquals(
            "--full-history HEAD", command.get(command.indexOf("--log-opts") + 1),
            "a branch someone else pushed and the clone fetched must not decide the verdict on the code checked out"
        );
    }

    @Test
    @SneakyThrows
    void namesNoCommitWhileHeadIsUnborn(@TempDir Path directory) {
        List<String> command = ScanSecretsMojo.dockerCommand(HistoryMount.of(directory), IMAGE, false);

        assertFalse(
            command.contains("--log-opts"),
            "Git fails on an unborn HEAD, and gitleaks reports a history it could not read as a clean one"
        );
    }

    @Test
    @SneakyThrows
    void refusesTheIgnoreFileGitleaksWouldReadFromTheTree(@TempDir Path directory) {
        ScanSecretsMojo.refuseIgnoreFile(directory);
        Files.writeString(directory.resolve(".gitleaksignore"), "0123abcd:config.properties:generic-api-key:3\n");
        IOException refusal = assertThrows(IOException.class, () -> ScanSecretsMojo.refuseIgnoreFile(directory));
        assertEquals(
            "Remove " + directory.resolve(".gitleaksignore") + "; gitleaks drops every finding it lists, so an "
                + "exception belongs in .gitleaks.toml instead",
            refusal.getMessage()
        );
    }
}
