package eu.ciechanowiec.airness.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.ModuleOutput;
import eu.ciechanowiec.airness.governance.artifact.ArtifactContentCheck;
import eu.ciechanowiec.airness.governance.artifact.ArtifactIdentity;
import eu.ciechanowiec.airness.governance.artifact.Sidecars;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.jar.JarFile;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;

/**
 * Airness reads its own finished artifacts with the rules it ships for a consumer's.
 *
 * <p>The {@code artifact-content} goal runs at verify on the module that produced the archive, and no module of this
 * build can run a goal of the plugin this build produces. What is reachable is the moment this module's tests run:
 * every module before it in the reactor has already been packaged, so its archive is on disk and can be read the way
 * the goal would read it.
 *
 * <p>The archives are those of the modules the root pom lists before this one, and each must exist. A test that reads
 * whatever it happens to find reports a clean verdict when it finds nothing, and a new module would otherwise ship an
 * archive no rule has read.
 *
 * <p>This module's own archive does not exist while its own tests run, so the consumer suite, which runs after every
 * other module, reads it.
 */
class SelfArtifactContentTest {

    // A starter is a template: the sources and workflows it holds are what airness:new writes.
    private static final String TEMPLATES = "airness/starters";
    private static final String THIS = "airness-maven-plugin";

    @Test
    void readsTheArchiveOfTheModulesBeforeThisOne() {
        assertTrue(modules().contains("airness-governance"), "the root pom lists the modules built before this one");
        assertFalse(modules().contains(THIS), "this module's archive does not exist yet");
    }

    @Test
    void packagesNothingIntoItsOwnArchivesThatItRefusesInAConsumersOne() {
        Path repository = SelfModules.repository();
        assertEquals(
            List.of(),
            modules().stream().map(repository::resolve)
                .flatMap(module -> broken(check(repository, module).findings()).stream()).toList(),
            "an archive of this repository answers to the rule this repository publishes for consumers"
        );
    }

    @Test
    void saysInEveryManifestWhichProductAndVersionItIs() {
        assertEquals(
            List.of(),
            modules().stream().map(module -> archive(SelfModules.repository().resolve(module)))
                .flatMap(archive -> broken(new ArtifactIdentity(archive, version(archive)).findings()).stream())
                .toList()
        );
    }

    @Test
    void shipsEveryDeclaredThirdPartyFileWithTheTextOfItsLicense() {
        assertEquals(
            List.of(),
            modules().stream().map(module -> archive(SelfModules.repository().resolve(module)))
                .flatMap(SelfArtifactContentTest::unlicensed).toList(),
            "a font travels with its declaration and the license file beside it"
        );
    }

    private static List<String> modules() {
        return SelfModules.directories().stream().map(module -> String.valueOf(module.getFileName()))
            .takeWhile(module -> !THIS.equals(module)).toList();
    }

    @SneakyThrows
    private static Stream<String> unlicensed(Path archive) {
        try (JarFile jar = new JarFile(archive.toFile())) {
            Set<String> licensed = jar.stream().map(ZipEntry::getName).filter(name -> name.endsWith("LICENSE.txt"))
                .map(SelfArtifactContentTest::directory).collect(Collectors.toUnmodifiableSet());
            return Sidecars.of(archive).keySet().stream().filter(file -> !licensed.contains(directory(file)))
                .map(file -> archive.getFileName() + "!" + file).toList().stream();
        }
    }

    private static String directory(String entry) {
        return entry.substring(0, entry.lastIndexOf('/') + 1);
    }

    // The version in the archive's name, which Maven takes from the project.
    private static String version(Path archive) {
        String name = String.valueOf(archive.getFileName());
        String module = String.valueOf(archive.getName(archive.getNameCount() - 3));
        return name.substring(module.length() + 1, name.length() - ".jar".length());
    }

    private static ArtifactContentCheck check(Path repository, Path module) {
        return new ArtifactContentCheck(
            archive(module),
            new ModuleOutput(module.resolve("target/classes"), module.resolve("target/test-classes")),
            repository,
            List.of()
        );
    }

    // The main archive, which a release build leaves beside the sources and Javadoc archives.
    @SneakyThrows
    private static Path archive(Path module) {
        String name = module.getFileName().toString();
        try (Stream<Path> built = Files.list(module.resolve("target"))) {
            List<Path> archives = built.filter(candidate -> candidate.getFileName().toString().startsWith(name + "-"))
                .filter(candidate -> candidate.getFileName().toString().endsWith(".jar"))
                .filter(candidate -> !candidate.getFileName().toString().matches(".*-(?:sources|javadoc)\\.jar"))
                .toList();
            if (archives.size() != 1) {
                throw new IllegalStateException(
                    "expected one packaged archive under " + module + " but found " + archives
                );
            }
            return archives.getFirst();
        }
    }

    private static List<String> broken(Collection<Findings> findings) {
        return findings.stream().map(
            verdict -> new Findings(
                verdict.headline(),
                verdict.offences().stream().filter(offence -> !offence.startsWith(TEMPLATES)).toList()
            )
        ).filter(verdict -> !verdict.clean()).map(Findings::report).toList();
    }
}
