package eu.ciechanowiec.airness.governance.self;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.Justification;
import eu.ciechanowiec.airness.governance.SelfModules;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.List;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The scope line the managed registry helper writes into a project's {@code .npmrc} lives no longer than the
 * registry it names.
 *
 * <p>A line that outlived its registry failed every later install with a refused connection, as after a project
 * moved from a SNAPSHOT harness to a released one, and routed the harness packages to whatever bound the port next.
 * This runs the helper itself and stops it each way a build ends it: with SIGTERM, as the build that started it
 * does, with SIGINT, as an interrupted terminal does, and by the end of the process that started it. Every other line
 * of the file stays. SIGKILL ends it with no chance to clean up, so the line a killed registry leaves goes when the
 * next registry starts.
 */
@Justification(
    "A test of this repository itself, which reads it through the fixtures the root package shares with every area."
        + " It sits with the other self tests, so its only tie is that package."
)
@SuppressWarnings("ClassOnlyUsedInOnePackage")
class SelfNpmRegistryRouteTest {

    private static final String HELPER
        = "airness-assets/src/main/resources/airness/project-files/node/.airness/npm-registry.py.asset";

    private static final String OWN = "registry=https://registry.npmjs.org/\nsave-exact=true\n";

    private static final String ROUTE = "@airness:registry=http://127.0.0.1:";

    private static final String TOKEN = "//registry.npmjs.org/:_authToken=fixture-not-a-real-token\n";

    private static final String OWNER_ONLY = "rw-------";

    private static final Duration LIMIT = Duration.ofSeconds(20);

    // Starts the registry the remaining arguments name under this shell, waits for its port file as the starters'
    // harness-registry-ready execution does, prints the registry's process id once it serves, and then waits for it,
    // ending with its exit status. A registry that never serves ends the shell with nothing printed.
    private static final String READY = """
        "$@" & registry=$!
        waited=0
        until [ -s "$0" ]; do
            [ "$waited" -ge 200 ] && exit 1
            sleep 0.1
            waited=$((waited + 1))
        done
        echo "$registry"
        wait "$registry"
        """;

    @TempDir
    private Path directory;

    @Test
    @SneakyThrows
    void removesItsLineAndKeepsTheOthersWhenTheBuildStopsIt() {
        Path npmrc = Files.writeString(this.directory.resolve(".npmrc"), OWN);
        Running running = this.started();
        assertTrue(Files.readString(npmrc).startsWith(OWN + ROUTE), Files.readString(npmrc));
        running.registry().destroy();
        assertEquals(0, running.exit(), "the build's SIGTERM is how a registry is meant to end");
        assertEquals(OWN, Files.readString(npmrc));
    }

    @Test
    @SneakyThrows
    void keepsAFileThatHoldsATokenReadableByItsOwnerAlone() {
        Path npmrc = Files.writeString(this.directory.resolve(".npmrc"), TOKEN);
        Files.setPosixFilePermissions(npmrc, PosixFilePermissions.fromString(OWNER_ONLY));
        Running running = this.started();
        assertEquals(OWNER_ONLY, PosixFilePermissions.toString(Files.getPosixFilePermissions(npmrc)));
        running.registry().destroy();
        running.exit();
        assertEquals(TOKEN, Files.readString(npmrc));
        assertEquals(OWNER_ONLY, PosixFilePermissions.toString(Files.getPosixFilePermissions(npmrc)));
        try (Stream<Path> files = Files.list(this.directory)) {
            assertEquals(
                List.of(), files.map(Path::toString).filter(name -> name.endsWith(".partial")).toList(),
                "no copy of the token outlives the write"
            );
        }
    }

    @Test
    @SneakyThrows
    void removesItsLineWhenInterrupted() {
        Path npmrc = Files.writeString(this.directory.resolve(".npmrc"), OWN);
        Running running = this.started();
        Process interrupt = new ProcessBuilder("kill", "-INT", String.valueOf(running.registry().pid())).start();
        assertEquals(0, interrupt.waitFor());
        assertEquals(0, running.exit(), "an interrupted registry stops as one the build stops");
        assertEquals(OWN, Files.readString(npmrc));
    }

    @Test
    @SneakyThrows
    void removesTheFileItWroteWhenTheProcessThatStartedItIsGone() {
        Path npmrc = this.directory.resolve(".npmrc");
        Running running = this.started();
        assertTrue(Files.readString(npmrc).startsWith(ROUTE));
        running.shell().destroyForcibly();
        assertTimeoutPreemptively(LIMIT, () -> running.registry().onExit().join(), "the registry outlives its parent");
        assertFalse(Files.exists(npmrc), "the line, all the file held, goes with the registry");
    }

    @Test
    @SneakyThrows
    void replacesTheLineAKilledRegistryLeft() {
        Path npmrc = Files.writeString(this.directory.resolve(".npmrc"), OWN);
        Running killed = this.started();
        killed.registry().destroyForcibly();
        killed.exit();
        String left = Files.readString(npmrc);
        assertTrue(left.startsWith(OWN + ROUTE), "SIGKILL leaves the registry no chance to remove its line");
        Files.delete(this.directory.resolve("registry.port"));
        Running next = this.started();
        String routed = Files.readString(npmrc);
        assertFalse(routed.contains(left.substring(OWN.length())), routed);
        assertEquals(1, routed.lines().filter(line -> line.startsWith(ROUTE)).count(), routed);
        next.registry().destroy();
        next.exit();
        assertEquals(OWN, Files.readString(npmrc));
    }

    // Starts the helper under the shell above and returns once it serves.
    @SneakyThrows
    private Running started() {
        Path port = this.directory.resolve("registry.port");
        List<String> command = Stream.concat(
            Stream.of("/bin/sh", "-c", READY, port.toString(), "python3"),
            Stream.of(
                SelfModules.repository().resolve(HELPER).toString(), "--port-file", port.toString(), "--npmrc",
                this.directory.resolve(".npmrc").toString(), "--scope", "@airness", "--fresh",
                this.directory.resolve("absent.tgz").toString()
            )
        ).toList();
        Process shell = new ProcessBuilder(command).directory(this.directory.toFile())
            .redirectError(this.directory.resolve("registry.log").toFile())
            .start();
        // The shell prints nothing after the process id, so its output is done with once that is read.
        try (
            BufferedReader output = new BufferedReader(
                new InputStreamReader(shell.getInputStream(), StandardCharsets.UTF_8)
            )
        ) {
            long registry = output.lines()
                .findFirst()
                .map(String::strip)
                .filter(line -> !line.isEmpty())
                .map(Long::parseLong)
                .orElseThrow(() -> new AssertionError("the registry did not start"));
            return new Running(shell, ProcessHandle.of(registry).orElseThrow());
        }
    }

    /**
     * A registry that serves, and the shell that started it, which ends with the registry's exit status.
     *
     * @param shell    the shell
     * @param registry the registry
     */
    private record Running(Process shell, ProcessHandle registry) {

        @SneakyThrows
        int exit() {
            assertTrue(this.shell.waitFor(LIMIT), "the registry did not stop");
            return this.shell.exitValue();
        }
    }
}
