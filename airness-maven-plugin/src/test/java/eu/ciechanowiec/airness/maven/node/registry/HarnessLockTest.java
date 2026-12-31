package eu.ciechanowiec.airness.maven.node.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import lombok.SneakyThrows;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class HarnessLockTest {

    private static final String VERSION = "1.0.0-SNAPSHOT";
    private static final String MANIFEST = """
        {"dependencies": {"react": "19.0.0"}, "devDependencies": {"@airness/node": "1.0.0-SNAPSHOT"}}
        """;
    // The first document is the package manager's own, which records nothing of the project.
    private static final String LOCK = """
        ---
        lockfileVersion: '9.0'
        importers:
          .:
            packageManagerDependencies:
              pnpm:
                specifier: 12.0.0
                version: 12.0.0
        ---
        lockfileVersion: '9.0'

        importers:

          .:
            dependencies:
              react:
                specifier: 19.0.0
                version: 19.0.0
            devDependencies:
              '@airness/node':
                specifier: 1.0.0-SNAPSHOT
                version: 1.0.0-SNAPSHOT(react@19.0.0)

        packages:

          '@airness/node@1.0.0-SNAPSHOT':
            resolution: {integrity: @INTEGRITY@}

          react@19.0.0:
            resolution: {integrity: sha512-react}
        """;

    @TempDir
    private Path directory;

    @BeforeEach
    void project() {
        this.manifest(MANIFEST);
        this.lock(LOCK);
    }

    @Test
    void acceptsALockThatRecordsWhatIsServedAndDeclared() {
        assertEquals(List.of(), this.problems());
    }

    @Test
    @SneakyThrows
    void namesAMissingLock() {
        Files.delete(this.file());
        assertEquals(List.of("the lockfile " + this.file() + " does not exist yet"), this.problems());
    }

    @Test
    void namesTheConflictMarkersOfAMerge() {
        this.lock("<<<<<<< ours\n" + LOCK);
        assertEquals(List.of("the lockfile " + this.file() + " holds merge conflict markers"), this.problems());
    }

    @Test
    void namesAServedPackageWithAnotherIntegrity() {
        this.lock(LOCK.replace("@INTEGRITY@", "sha512-other"));
        this.assertStale(
            "@airness/node@1.0.0-SNAPSHOT: the lockfile records sha512-other, but " + this.served().file() + " has "
                + this.served().integrity()
        );
    }

    @Test
    void comparesTheIntegrityOfTheServedVersionAlone() {
        this.lock(LOCK.replace("node@1.0.0-SNAPSHOT", "node@0.9.0").replace("@INTEGRITY@", "sha512-other"));
        assertEquals(List.of(), this.problems());
    }

    @Test
    void namesALockWrittenBeforeTheHarnessVersionWasRaised() {
        this.lock(LOCK.replace("specifier: 1.0.0-SNAPSHOT", "specifier: 0.9.0"));
        this.assertStale(
            "@airness/node in importer .: its package.json asks for 1.0.0-SNAPSHOT, which " + this.served().file()
                + " serves, but the lockfile records specifier 0.9.0"
        );
    }

    @Test
    void namesAServedPackageTheLockDoesNotRecord() {
        this.lock(LOCK.replace("'@airness/node':", "'@airness/other':"));
        this.assertStale(
            "@airness/node in importer .: its package.json asks for 1.0.0-SNAPSHOT, which " + this.served().file()
                + " serves, but the lockfile records no specifier",
            "@airness/other in importer .: the lockfile records specifier 1.0.0-SNAPSHOT, but its package.json no"
                + " longer names it"
        );
    }

    @Test
    void namesADependencyThatWasAddedOrGivenAnotherVersion() {
        this.manifest(MANIFEST.replace("{\"react\": \"19.0.0\"}", "{\"react\": \"19.1.0\", \"zod\": \"4.0.0\"}"));
        this.assertStale(
            "react in importer .: its package.json asks for 19.1.0, but the lockfile records specifier 19.0.0",
            "zod in importer .: its package.json asks for 4.0.0, but the lockfile records no specifier"
        );
    }

    @Test
    void namesADependencyThatMovedToAnotherKind() {
        this.manifest(MANIFEST.replace("\"dependencies\"", "\"optionalDependencies\""));
        this.assertStale(
            "react in importer .: its package.json names it under optionalDependencies, but the lockfile records it"
                + " under dependencies"
        );
    }

    @Test
    void readsAPeerAsADependencyWherePnpmInstallsPeers() {
        this.manifest(MANIFEST.replace("\"dependencies\"", "\"peerDependencies\""));
        this.assertStale(
            "react in importer .: the lockfile records specifier 19.0.0, but its package.json no longer names it"
        );
        this.lock(LOCK.replace("importers:\n\n", "settings:\n  autoInstallPeers: true\n\nimporters:\n\n"));
        assertEquals(List.of(), this.problems());
    }

    @Test
    void readsANameInTwoSectionsAsPnpmRecordsIt() {
        this.manifest(MANIFEST.replace("{\"@airness/node\"", "{\"react\": \"18.0.0\", \"@airness/node\""));
        assertEquals(List.of(), this.problems());
    }

    @Test
    @SneakyThrows
    void leavesTheSpecifierOfAnOverriddenDependencyOutOfAccount() {
        this.manifest(MANIFEST.replace("19.0.0", "^19.0.0"));
        Files.writeString(this.directory.resolve("pnpm-workspace.yaml"), "overrides:\n  react@>=19: 19.0.0\n");
        assertEquals(List.of(), this.problems());
        Files.writeString(this.directory.resolve("pnpm-workspace.yaml"), "overrides:\n  parent>react: 19.0.0\n");
        this.assertStale(
            "react in importer .: its package.json asks for ^19.0.0, but the lockfile records specifier 19.0.0"
        );
    }

    @Test
    void leavesAnImporterWithoutAPackageJsonOutOfAccount() {
        this.lock(LOCK.replace("\n  .:\n    dependencies", "\n  gone:\n    dependencies"));
        assertEquals(List.of(), this.problems());
    }

    @SneakyThrows
    private PackedPackage served() {
        return PackedPackage.read(
            Tarballs.packed(this.directory.resolve("node.tgz"), "@airness/node", VERSION, "export {}\n")
        );
    }

    private void assertStale(String... entries) {
        String heading = "the lockfile " + this.file() + " is stale, so a frozen install would refuse it:";
        List<String> problems = this.problems();
        assertEquals(heading, problems.getFirst());
        assertEquals(List.of(entries), problems.stream().skip(1).map(String::strip).toList());
    }

    @SneakyThrows
    private List<String> problems() {
        return new HarnessLock(this.directory, List.of(this.served())).problems();
    }

    private Path file() {
        return this.directory.resolve("pnpm-lock.yaml");
    }

    @SneakyThrows
    private void lock(String text) {
        Files.writeString(this.file(), text.replace("@INTEGRITY@", this.served().integrity()));
    }

    @SneakyThrows
    private void manifest(String text) {
        Files.writeString(this.directory.resolve("package.json"), text);
    }
}
