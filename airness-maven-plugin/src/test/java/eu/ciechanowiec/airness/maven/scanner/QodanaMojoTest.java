package eu.ciechanowiec.airness.maven.scanner;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.maven.LocalRepository;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class QodanaMojoTest {

    private static final int SCAN_EXIT = 255;

    @Test
    void mountsOnlyTheResolvedMavenRepositoryReadOnly(
        @TempDir Path directory
    ) {
        Path localRepository = directory.resolve("repository");
        List<String> command = QodanaMojo.dockerCommand(
            new QodanaPaths(
                directory.resolve("project"), directory.resolve("output"),
                directory.resolve("profile.xml"),
                new QodanaPaths.Environment(directory.resolve("roots.pem"), LocalRepository.at(localRepository)),
                List.of()
            ),
            "qodana:test", Optional.empty()
        );
        assertTrue(command.contains(localRepository + ":/opt/maven-repository:ro"));
        assertTrue(command.getLast().contains(QodanaSnapshot.SCRIPT));
        assertTrue(
            command.getLast().contains("cp -as --remove-destination /opt/maven-repository/. /data/cache/.m2/; ")
        );
        assertTrue(command.getLast().contains("_remote.repositories"));
        assertTrue(command.getLast().startsWith("set -- /opt/project /data/project /data/results/source-files; "));
    }

    @Test
    void mountsEveryTailReadOnlyAndLetsTheHeadWinOverIt(@TempDir Path directory) {
        Path head = directory.resolve("head");
        LocalRepository repository = new LocalRepository(
            head, List.of(directory.resolve("first"), directory.resolve("second"))
        );
        List<String> command = QodanaMojo.dockerCommand(
            new QodanaPaths(
                directory.resolve("project"), directory.resolve("output"), directory.resolve("profile.xml"),
                new QodanaPaths.Environment(directory.resolve("roots.pem"), repository), List.of()
            ),
            "qodana:test", Optional.empty()
        );
        assertTrue(command.contains(head + ":/opt/maven-repository:ro"));
        assertTrue(command.contains(directory.resolve("first") + ":/opt/maven-repository-tail-1:ro"));
        assertTrue(command.contains(directory.resolve("second") + ":/opt/maven-repository-tail-2:ro"));
        assertTrue(
            command.getLast().contains(
                "cp -as --remove-destination /opt/maven-repository-tail-2/. /data/cache/.m2/; "
                    + "cp -as --remove-destination /opt/maven-repository-tail-1/. /data/cache/.m2/; "
                    + "cp -as --remove-destination /opt/maven-repository/. /data/cache/.m2/; "
            ),
            "the last tail is linked first, so the repositories before it replace what they also hold"
        );
    }

    @Test
    void mountsALinkedWorktreesGitDirectoriesAndHandsThemToTheCopy(@TempDir Path directory) {
        List<String> metadata = List.of("-v", "/own:" + QodanaSnapshot.OWN + ":ro", "-v", "/common:/c:ro");
        List<String> command = QodanaMojo.dockerCommand(
            new QodanaPaths(
                directory.resolve("project"), directory.resolve("output"), directory.resolve("profile.xml"),
                new QodanaPaths.Environment(
                    directory.resolve("roots.pem"), LocalRepository.at(directory.resolve("repository"))
                ),
                metadata
            ),
            "qodana:test", Optional.empty()
        );
        int entrypoint = command.indexOf("--entrypoint");
        assertEquals(metadata, command.subList(entrypoint - metadata.size(), entrypoint), "mounted read-only");
        assertTrue(
            command.getLast().startsWith(
                "set -- /opt/project /data/project /data/results/source-files " + QodanaSnapshot.OWN + " "
                    + QodanaSnapshot.COMMON + "; "
            ),
            "the copy is made from the worktree's own and common Git directories"
        );
    }

    @Test
    void handsTheResultsBackToTheOwnerOfTheOutputAndKeepsTheScansStatus(@TempDir Path directory) {
        String script = command(directory, Optional.of("1000:1001")).getLast();
        int scan = script.indexOf("/opt/idea/bin/qodana scan");
        int handBack = script.indexOf("chown -R 1000:1001 /data/results; ");
        assertAll(
            () -> assertFalse(script.contains("exec "), "the shell outlives the scan to hand its results back"),
            () -> assertTrue(scan >= 0 && handBack > scan, "the results are handed back after the scan"),
            () -> assertTrue(script.contains("trap 'kill -TERM \"$scan\" 2>/dev/null' INT TERM; ")),
            () -> assertTrue(script.endsWith("exit \"$status\""), "the scan's status tells findings from failure")
        );
    }

    @Test
    @SneakyThrows
    void handsTheResultsBackEvenWhenTheScanReportsFindingsUnderErrexit(@TempDir Path directory) {
        String script = command(directory, Optional.of("1000:1001")).getLast();
        String tail = script.substring(script.indexOf(" & scan=$!; "))
            .replace("chown -R 1000:1001 /data/results", "echo handed back");
        String failingScan = "set -eu; (exit " + SCAN_EXIT + ")" + tail;
        Process shell = new ProcessBuilder("sh", "-c", failingScan).redirectErrorStream(true).start();
        String printed = new String(shell.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exit = shell.waitFor();
        assertAll(
            () -> assertEquals("handed back", printed.strip(), "the hand-back runs after a failing scan"),
            () -> assertEquals(SCAN_EXIT, exit, "the scan's own status is the container's")
        );
    }

    @Test
    void handsNothingBackWhereTheOutputHasNoUnixOwner(@TempDir Path directory) {
        String script = command(directory, Optional.empty()).getLast();
        assertAll(
            () -> assertFalse(script.contains("chown")),
            () -> assertTrue(script.endsWith("exit \"$status\""))
        );
    }

    @Test
    @SneakyThrows
    void readsTheOwnerOfTheOutputDirectoryWhereTheFileSystemKeepsOne(@TempDir Path directory) {
        Optional<String> owner = QodanaMojo.owner(directory);
        assertAll(
            () -> assertEquals(
                directory.getFileSystem().supportedFileAttributeViews().contains("unix"), owner.isPresent()
            ),
            () -> assertTrue(owner.map(given -> given.matches("\\d+:\\d+")).orElse(true), owner::toString)
        );
    }

    private static List<String> command(Path directory, Optional<String> owner) {
        return QodanaMojo.dockerCommand(
            new QodanaPaths(
                directory.resolve("project"), directory.resolve("output"), directory.resolve("profile.xml"),
                new QodanaPaths.Environment(
                    directory.resolve("roots.pem"), LocalRepository.at(directory.resolve("repository"))
                ),
                List.of()
            ),
            "qodana:test", owner
        );
    }
}
