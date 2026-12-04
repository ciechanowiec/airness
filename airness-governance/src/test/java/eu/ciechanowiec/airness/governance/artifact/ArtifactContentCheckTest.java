package eu.ciechanowiec.airness.governance.artifact;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.ArchiveFixture;
import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.ModuleOutput;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ArtifactContentCheckTest {

    private static final String DEVELOPMENT = "Source or development files packaged in the JAR";
    private static final String LOCAL = "Machine-local repository paths packaged in the JAR";
    private static final String MAIN = "main";
    private static final String SECRETS = "Recognizable secret material packaged in the JAR";
    private static final String TEST = "test";
    private static final String TESTS = "Test-only output packaged in the JAR";
    private static final String UNSAFE = "Duplicate or unsafe JAR entries";
    private static final String VALUE = "value";
    private static final String BYTECODE = "bytecode";
    // As many entries as a large shaded application archive carries.
    private static final int SHADED_ENTRIES = 200_000;

    @TempDir
    private Path directory;

    @Test
    void acceptsProductionOutputAndOrdinaryMetadata() {
        for (String prefix : List.of("", "BOOT-INF/classes/")) {
            Path main = this.output(MAIN, "com/example/Example.class");
            Path jar = this.jar(
                Map.of(
                    prefix + "com/example/", "",
                    prefix + "com/example/Example.class", "bytecode",
                    "META-INF/MANIFEST.MF", "Manifest-Version: 1.0\n"
                )
            );
            assertTrue(this.check(jar, main, this.directory.resolve(TEST)).stream().allMatch(Findings::clean));
        }
    }

    @Test
    void rejectsUnsafeAndDevelopmentEntries() {
        for (String prefix : List.of("", "BOOT-INF/classes/")) {
            Path jar = this.jar(Map.of(prefix + "../outside.txt", VALUE, prefix + ".idea/workspace.xml", VALUE));
            List<Findings> findings = this.check(jar, this.directory.resolve(MAIN), this.directory.resolve(TEST));
            assertEquals(List.of(prefix + "../outside.txt"), offences(findings, UNSAFE));
            assertEquals(List.of(prefix + ".idea/workspace.xml"), offences(findings, DEVELOPMENT));
        }
    }

    @Test
    void recognizesEveryUnsafePathShapeAndDevelopmentFileShape() {
        Path jar = this.jar(
            Map.of(
                "/absolute.txt", VALUE,
                "\\absolute.txt", VALUE,
                "C:drive.txt", VALUE,
                "folder\\child.txt", VALUE,
                "folder\\..\\outside.txt", VALUE,
                "Source.java", VALUE,
                "module.iml", VALUE,
                ".classpath", VALUE
            )
        );
        List<Findings> findings = this.check(jar, this.directory.resolve(MAIN), this.directory.resolve(TEST));
        assertEquals(5, offences(findings, UNSAFE).size());
        assertEquals(3, offences(findings, DEVELOPMENT).size());
    }

    @Test
    void rejectsOutputThatExistsOnlyInTheTestDirectory() {
        for (String prefix : List.of("", "BOOT-INF/classes/")) {
            Path test = this.output(TEST, "com/example/FixtureTest.class");
            Path jar = this.jar(Map.of(prefix + "com/example/FixtureTest.class", "bytecode"));
            assertEquals(
                List.of(prefix + "com/example/FixtureTest.class"),
                offences(this.check(jar, this.directory.resolve(MAIN), test), TESTS)
            );
        }
    }

    @Test
    void rejectsTheMachinePathInsidePackagedBytes() {
        Path jar = this.jar(Map.of("build.properties", this.directory.toString()));
        assertEquals(
            List.of("build.properties"),
            offences(this.check(jar, this.directory.resolve(MAIN), this.directory.resolve(TEST)), LOCAL)
        );
    }

    @Test
    void rejectsRecognizablePrivateKeyMaterial() {
        String key = "-----BEGIN PRIVATE KEY-----\nfixture\n-----END PRIVATE KEY-----";
        Path jar = this.jar(Map.of("credentials.txt", key));
        assertEquals(
            List.of("credentials.txt"),
            offences(this.check(jar, this.directory.resolve(MAIN), this.directory.resolve(TEST)), SECRETS)
        );
    }

    @Test
    void recognizesRepositoryAndGitHubCredentialShapes() {
        Path jar = this.jar(
            Map.of(
                "aws.txt", "AKIA1234567890123456",
                "github.txt", "ghp_12345678901234567890"
            )
        );
        assertEquals(
            2,
            offences(this.check(jar, this.directory.resolve(MAIN), this.directory.resolve(TEST)), SECRETS)
                .size()
        );
    }

    @Test
    void doesNotTreatProductionOutputAsTestOnlyWhenBothDirectoriesContainIt() {
        for (String prefix : List.of("", "BOOT-INF/classes/")) {
            Path main = this.output("main-shared", "com/example/Shared.class");
            Path test = this.output("test-shared", "com/example/Shared.class");
            Path jar = this.jar(Map.of(prefix + "com/example/Shared.class", "bytecode"));
            assertTrue(offences(this.check(jar, main, test), TESTS).isEmpty());
        }
    }

    @Test
    void reportsAnUnreadableArchive() {
        Path archive = this.output("broken", "artifact.jar").resolve("artifact.jar");
        assertThrows(
            UncheckedIOException.class,
            () -> this.check(archive, this.directory.resolve(MAIN), this.directory.resolve(TEST))
        );
    }

    @Test
    void readsDevelopmentFilesAPackagingPluginAddedAndNotOnesADependencyPublished() {
        Path vendor = this.jar(Map.of("OSGI-OPT/src/com/example/Vendored.java", VALUE));
        Path shipped = this.jar(
            Map.of("OSGI-OPT/src/com/example/Vendored.java", VALUE, ".idea/workspace.xml", VALUE)
        );
        assertEquals(
            List.of(".idea/workspace.xml"),
            offences(
                this.check(
                    shipped, this.directory.resolve(MAIN), this.directory.resolve(TEST), List.of(vendor)
                ),
                DEVELOPMENT
            ),
            "a library publishing its own sources reports on that library and not on the project vendoring it"
        );
    }

    @Test
    void readsSecretMaterialThisModuleShippedAndNotMaterialADependencyPublished() {
        String credential = "ghp_12345678901234567890";
        Path vendor = this.jar(Map.of("com/example/Vendored.class", credential));
        Path shipped = this.jar(Map.of("com/example/Vendored.class", credential, "own.txt", credential));
        assertEquals(
            List.of("own.txt"),
            offences(
                this.check(
                    shipped, this.directory.resolve(MAIN), this.directory.resolve(TEST), List.of(vendor)
                ),
                SECRETS
            ),
            "a credential shape inside a dependency's published bytes is that dependency's to answer for"
        );
    }

    @Test
    void readsAnUnsafeEntryWhicheverArchiveSuppliedIt() {
        Path vendor = this.jar(Map.of("../outside.txt", VALUE));
        Path shipped = this.jar(Map.of("../outside.txt", VALUE));
        assertEquals(
            List.of("../outside.txt"),
            offences(
                this.check(
                    shipped, this.directory.resolve(MAIN), this.directory.resolve(TEST), List.of(vendor)
                ),
                UNSAFE
            ),
            "an entry that escapes the extraction directory is dangerous whichever archive wrote it"
        );
    }

    @Test
    void reportsEveryRepeatOfAnEntryNameAfterItsFirst() {
        assertEquals(
            List.of("a.txt", "a.txt", "../c.txt"),
            ArtifactContentCheck.unsafeEntries(List.of("a.txt", "b.txt", "a.txt", "a.txt", "../c.txt")),
            "the first entry under a name is the one an extractor keeps, so each later one is the ambiguity"
        );
    }

    @Test
    void findsTheRepeatsOfAShadedArchiveInLinearTime() {
        List<String> names = Stream.concat(
            IntStream.range(0, SHADED_ENTRIES).mapToObj("com/example/shaded/Type%06d.class"::formatted),
            Stream.of("com/example/shaded/Type000000.class")
        ).toList();
        List<String> repeats = assertTimeoutPreemptively(
            Duration.ofSeconds(2), () -> ArtifactContentCheck.unsafeEntries(names),
            "each of the entries is read once rather than searched for among the others"
        );
        assertEquals(List.of("com/example/shaded/Type000000.class"), repeats);
    }

    private List<Findings> check(Path jar, Path main, Path test) {
        return this.check(jar, main, test, List.of());
    }

    private List<Findings> check(Path jar, Path main, Path test, Collection<Path> vendored) {
        return new ArtifactContentCheck(
            jar, new ModuleOutput(main, test), this.directory, vendored
        ).findings();
    }

    private Path output(String name, String entry) {
        return new ArchiveFixture(this.directory).output(name, entry, BYTECODE);
    }

    private Path jar(Map<String, String> entries) {
        return new ArchiveFixture(this.directory).jar(entries);
    }

    private static List<String> offences(Collection<Findings> findings, String headline) {
        return ArchiveFixture.offences(findings, headline);
    }
}
