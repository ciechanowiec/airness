package eu.ciechanowiec.airness.maven.node.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.maven.LocalRepository;
import java.io.BufferedReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The scope line a registry adds to a project's {@code .npmrc} lives no longer than the registry it names. A line that
 * outlived it would fail every later install with a refused connection, or route the harness packages to whatever
 * binds the port next.
 */
class HarnessRegistryTest {

    private static final String OWN = "registry=https://registry.npmjs.org/\nsave-exact=true\n";
    private static final String ROUTE = "@airness:registry=http://127.0.0.1:";
    private static final String SNAPSHOT = "9.8.8-SNAPSHOT";
    private static final String INSTALLED
        = "eu/ciechanowiec/airness-node/9.8.8-SNAPSHOT/airness-node-9.8.8-SNAPSHOT.tgz";
    private static final String OWNER_ONLY = "rw-------";
    private static final Duration LIMIT = Duration.ofMinutes(1);
    // Routes the project it is given to a registry of its own and waits to be ended from outside.
    private static final String BUILD = """
        import eu.ciechanowiec.airness.maven.node.registry.HarnessRegistry;

        void main(String[] arguments) throws Exception {
            HarnessRegistry.start(List.of(Path.of(arguments[0])), List.of());
            IO.println("serving");
            new CountDownLatch(1).await();
        }
        """;

    @TempDir
    private Path directory;

    @Test
    void namesTheInstalledTarballOfEachHarnessPackageAnApplicationInstalls() {
        assertEquals(
            List.of(this.directory.resolve(INSTALLED)),
            HarnessRegistry.tarballs(
                LocalRepository.at(this.directory), Set.of("react", "@airness/node", "@airness/nodes"), SNAPSHOT
            ),
            "a package no Airness module packs is installed from its own registry"
        );
    }

    @Test
    @SneakyThrows
    void findsATarballInTheRepositoryBehindTheOneTheBuildInstallsInto() {
        Path shared = this.directory.resolve("shared");
        Path tarball = shared.resolve(INSTALLED);
        Files.createDirectories(tarball.getParent());
        Files.createFile(tarball);
        LocalRepository repository = new LocalRepository(this.directory.resolve("own"), List.of(shared));
        assertEquals(tarball, HarnessRegistry.tarball(repository, "airness-node", SNAPSHOT));
    }

    @Test
    void refusesATarballThatIsNotInstalledAndRoutesNothing() {
        Path missing = this.directory.resolve("missing.tgz");
        IOException refusal = assertThrows(
            IOException.class, () -> HarnessRegistry.start(List.of(this.directory), List.of(missing))
        );
        assertTrue(refusal.toString().contains("Install the local Airness artifacts first"), refusal::toString);
        assertFalse(Files.exists(this.npmrc()));
    }

    @Test
    @SneakyThrows
    void removesItsLineAndKeepsTheOthersWhenItCloses() {
        Files.writeString(this.npmrc(), OWN);
        try (HarnessRegistry _ = this.started()) {
            assertTrue(Files.readString(this.npmrc()).startsWith(OWN + ROUTE), Files.readString(this.npmrc()));
        }
        assertEquals(OWN, Files.readString(this.npmrc()));
    }

    @Test
    @SneakyThrows
    void changesNothingWhenItClosesAgain() {
        Files.writeString(this.npmrc(), OWN);
        this.assertClosesOnce(this.started());
    }

    @SneakyThrows
    private void assertClosesOnce(HarnessRegistry registry) {
        registry.close();
        String line = ROUTE + "9/\n";
        Files.writeString(this.npmrc(), line);
        registry.close();
        assertEquals(line, Files.readString(this.npmrc()));
    }

    @Test
    @SneakyThrows
    void removesTheFileItWrote() {
        try (HarnessRegistry _ = this.started()) {
            assertTrue(Files.readString(this.npmrc()).startsWith(ROUTE));
        }
        assertFalse(Files.exists(this.npmrc()), "the line, all the file held, goes with the registry");
    }

    @Test
    @SneakyThrows
    void toleratesAFileThatIsGoneWhenItCloses() {
        try (HarnessRegistry _ = this.started()) {
            Files.delete(this.npmrc());
        }
        assertFalse(Files.exists(this.npmrc()));
    }

    @Test
    @SneakyThrows
    void replacesTheLineAKilledBuildLeft() {
        // Nothing listens on the discard port of this machine.
        String left = ROUTE + "9/";
        Files.writeString(this.npmrc(), OWN + left + "\n");
        try (HarnessRegistry _ = this.started()) {
            List<String> lines = Files.readAllLines(this.npmrc());
            assertFalse(lines.contains(left), lines::toString);
            assertEquals(1, lines.stream().filter(line -> line.startsWith(ROUTE)).count(), lines::toString);
        }
        assertEquals(OWN, Files.readString(this.npmrc()));
    }

    @Test
    @SneakyThrows
    void leavesTheLineOfARegistryThatStartedLater() {
        this.assertLeavesTheRouteOfTheNext(this.started());
    }

    @SneakyThrows
    private void assertLeavesTheRouteOfTheNext(HarnessRegistry first) {
        try (HarnessRegistry _ = this.started()) {
            List<String> routed = Files.readAllLines(this.npmrc());
            first.close();
            assertEquals(List.of(routed.getLast()), Files.readAllLines(this.npmrc()));
        }
    }

    @Test
    @SneakyThrows
    void keepsAFileThatMayHoldATokenReadableByItsOwnerAlone() {
        Files.writeString(this.npmrc(), OWN);
        Files.setPosixFilePermissions(this.npmrc(), PosixFilePermissions.fromString(OWNER_ONLY));
        try (HarnessRegistry _ = this.started()) {
            assertEquals(OWNER_ONLY, this.permissions());
        }
        assertEquals(OWNER_ONLY, this.permissions());
        try (Stream<Path> files = Files.list(this.directory)) {
            assertEquals(
                List.of(), files.map(Path::toString).filter(name -> name.endsWith(".partial")).toList(),
                "no copy of the file outlives the write"
            );
        }
    }

    @Test
    @SneakyThrows
    void routesNoProjectWhenOneCannotBeRouted() {
        Path unwritable = this.directory.resolve("absent");
        Path tarball = this.tarball();
        assertThrows(
            IOException.class, () -> HarnessRegistry.start(List.of(this.directory, unwritable), List.of(tarball))
        );
        assertFalse(Files.exists(this.npmrc()), "the line of the project already routed goes again");
    }

    // Every signal that ends a JVM runs the same hook. Whatever started this test may ignore another one than SIGTERM,
    // as nohup does, and the process started here inherits that.
    @Test
    @SneakyThrows
    void removesItsLineWhenTheBuildIsInterrupted() {
        Files.writeString(this.npmrc(), OWN);
        Path program = Files.writeString(this.directory.resolve("Build.java"), BUILD);
        Process build = new ProcessBuilder(
            Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-cp",
            System.getProperty("java.class.path"), program.toString(), this.directory.toString()
        ).redirectError(ProcessBuilder.Redirect.INHERIT).start();
        try (BufferedReader output = build.inputReader()) {
            assertEquals("serving", output.readLine());
            assertTrue(Files.readString(this.npmrc()).contains(ROUTE));
            build.destroy();
            assertTrue(build.waitFor(LIMIT), "the build did not end");
            assertEquals(OWN, Files.readString(this.npmrc()));
        } finally {
            build.destroyForcibly();
        }
    }

    @SneakyThrows
    private HarnessRegistry started() {
        return HarnessRegistry.start(List.of(this.directory), List.of(this.tarball()));
    }

    private Path tarball() {
        return Tarballs.packed(this.directory.resolve("node.tgz"), "@airness/node", "1.0.0-SNAPSHOT", "export {}\n");
    }

    private Path npmrc() {
        return this.directory.resolve(".npmrc");
    }

    @SneakyThrows
    private String permissions() {
        return PosixFilePermissions.toString(Files.getPosixFilePermissions(this.npmrc()));
    }
}
