package eu.ciechanowiec.airness.it.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.Harness;
import eu.ciechanowiec.airness.it.PomEdits;
import eu.ciechanowiec.airness.it.RepositoryFixtures;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

// These fixtures use the installed goal and Spring Boot's actual repackager. Preparation deliberately invokes
// packaging goals alone, and only the subsequent enforced artifact check supplies a verdict.
@Tag("repository")
@ResourceLock("repository")
class BootPackagedOutputTest {

    private static final String ARCHIVE = "target/consumer-9.4.2.jar";
    private static final String ARTIFACT_CONTENT = "airness:artifact-content";
    private static final String NATIVE_MANIFEST = "native.mf";
    private static final String MISSING_NATIVE = "missing-native.jar";
    private static final String UNDECLARED = "Restricted native access the manifest does not declare";
    private static final String TEST_CLASS = "BOOT-INF/classes/org/sample/ExampleTest.class";
    private static final String COMPILED_TEST = "target/test-classes/org/sample/ExampleTest.class";

    private static final String POM = """
        <?xml version="1.0" encoding="UTF-8"?>
        <project xmlns="http://maven.apache.org/POM/4.0.0">
            <modelVersion>4.0.0</modelVersion>

            <parent>
                <groupId>eu.ciechanowiec</groupId>
                <artifactId>airness-parent-spring-boot</artifactId>
                <version>@AIRNESS_VERSION@</version>
            </parent>

            <groupId>org.sample</groupId>
            <artifactId>consumer</artifactId>
            <version>9.4.2</version>

            <properties>
                <airness.package.root>org.sample</airness.package.root>
            </properties>

            <build>
                <plugins>
                    <plugin>
                        <groupId>org.springframework.boot</groupId>
                        <artifactId>spring-boot-maven-plugin</artifactId>
                        <configuration>
                            <mainClass>org.sample.NativeApplication</mainClass>
                        </configuration>
                    </plugin>
                </plugins>
            </build>
        </project>
        """;

    private static final String DECLARED_MANIFEST = """
        Enable-Native-Access: ALL-UNNAMED
        """;

    private static final String INVALID_MANIFEST = """
        Enable-Native-Access: false
        """;

    // Spring Boot moves the application's META-INF entries to the archive root, so either place is accepted.
    @Test
    void aSpringBootArchiveCarriesTheGeneratedThirdPartyNotices() {
        assertTrue(
            Run.LISTING.matches("^(BOOT-INF/classes/)?META-INF/THIRD-PARTY-NOTICES[.]txt$"), Run.LISTING::toString
        );
    }

    @Test
    void bootApplicationNativeAccessIsEnforced() {
        assertEquals(1, Run.NATIVE_MISSING.status(), Run.NATIVE_MISSING::toString);
    }

    @Test
    void bootRefusalIdentifiesTheNativeAccessRule() {
        assertTrue(Run.NATIVE_MISSING.matches(UNDECLARED), Run.NATIVE_MISSING::toString);
    }

    @Test
    void missingNativeAccessNamesThePackagedApplicationClass() {
        assertTrue(
            Run.NATIVE_MISSING.matches("BOOT-INF/classes/org/sample/NativeApplication[.]class"),
            Run.NATIVE_MISSING::toString
        );
    }

    @Test
    void theCorrectlyDeclaredBootArchiveIsAccepted() {
        assertEquals(0, Run.NATIVE_VALID.status(), Run.NATIVE_VALID::toString);
    }

    @Test
    void theValidNativeDeclarationPermitsTheActualCall() {
        assertEquals(0, Run.NATIVE_LAUNCH.status(), Run.NATIVE_LAUNCH::toString);
    }

    @Test
    void theApplicationReachedItsNativeOperation() {
        assertTrue(Run.NATIVE_LAUNCH.matches("native-access-ready"), Run.NATIVE_LAUNCH::toString);
    }

    @Test
    void bootCannotShipTestOnlyOutput() {
        assertEquals(1, Run.TEST_OUTPUT.status(), Run.TEST_OUTPUT::toString);
    }

    @Test
    void bootRefusalIdentifiesTheTestOutputRule() {
        assertTrue(Run.TEST_OUTPUT.matches("Test-only output packaged in the JAR"), Run.TEST_OUTPUT::toString);
    }

    @Test
    void theTestOnlyOutputNamesItsPackagedPath() {
        assertTrue(
            Run.TEST_OUTPUT.matches("BOOT-INF/classes/org/sample/ExampleTest[.]class"), Run.TEST_OUTPUT::toString
        );
    }

    @Test
    void theTestOnlyRefusalIsIndependentOfNativeAccess() {
        assertFalse(
            Run.TEST_OUTPUT.matches(UNDECLARED + "|Invalid native-access manifest declaration"),
            Run.TEST_OUTPUT::toString
        );
    }

    @Test
    void anInvalidNativeDeclarationIsRefused() {
        assertEquals(1, Run.NATIVE_INVALID.status(), Run.NATIVE_INVALID::toString);
    }

    @Test
    void theInvalidDeclarationNamesItsRepair() {
        assertTrue(
            Run.NATIVE_INVALID.matches("META-INF/MANIFEST[.]MF: Enable-Native-Access must be exactly ALL-UNNAMED"),
            Run.NATIVE_INVALID::toString
        );
    }

    @Test
    void anInvalidDeclarationIsNotAlsoReportedAsMissing() {
        assertFalse(Run.NATIVE_INVALID.matches(UNDECLARED), Run.NATIVE_INVALID::toString);
    }

    @Test
    void theJvmAlsoRejectsTheInvalidDeclaration() {
        assertEquals(1, Run.INVALID_LAUNCH.status(), Run.INVALID_LAUNCH::toString);
    }

    @Test
    void jvmRefusalNamesTheManifestValue() {
        assertTrue(
            Run.INVALID_LAUNCH.matches("illegal value \"false\" for Enable-Native-Access"), Run.INVALID_LAUNCH::toString
        );
    }

    /**
     * The builds and launches every test reads, each on the archive the step before it left, run once and in this
     * order when the first test reaches them.
     */
    private static final class Run {

        private static final Consumer CONSUMER = Consumer.copy("boot-artifact-content").write("pom.xml", POM)
            .edit("pom.xml", pom -> PomEdits.ownMetadata(pom, "consumer"))
            .copyFrom(
                Harness.fixture("repository/NativeApplication.java"), "src/main/java/org/sample/NativeApplication.java"
            ).prepare(
                "boot_artifact_build", "--quiet", "resources:resources", "compiler:compile", "compiler:testCompile",
                "airness:third-party-notices", "jar:jar", "spring-boot:repackage"
            );
        private static final Execution LISTING = RepositoryFixtures.listing(CONSUMER, "boot_artifact_listing", ARCHIVE);
        private static final Execution NATIVE_MISSING = CONSUMER.maven("boot_native_missing", ARTIFACT_CONTENT);
        private static final Execution NATIVE_VALID = manifested(
            CONSUMER.copyFrom(CONSUMER.directory().resolve(ARCHIVE), MISSING_NATIVE), "boot_native_manifest",
            DECLARED_MANIFEST
        ).maven("boot_native_valid", ARTIFACT_CONTENT);
        private static final Execution NATIVE_LAUNCH = launched("boot_native_launch");
        private static final Execution TEST_OUTPUT = RepositoryFixtures.required(
            CONSUMER.copyFrom(CONSUMER.directory().resolve(COMPILED_TEST), "injected/" + TEST_CLASS),
            "boot_test_output_update", "jar", "--update", "--file", ARCHIVE, "-C", "injected", TEST_CLASS
        ).maven("boot_test_output", ARTIFACT_CONTENT);
        private static final Execution NATIVE_INVALID = manifested(
            CONSUMER.copyFrom(CONSUMER.directory().resolve(MISSING_NATIVE), ARCHIVE), "boot_invalid_manifest",
            INVALID_MANIFEST
        ).maven("boot_native_invalid", ARTIFACT_CONTENT);
        private static final Execution INVALID_LAUNCH = launched("boot_invalid_launch");

        // Writes a manifest declaration and merges it into the archive, as jar --update merges a manifest.
        private static Consumer manifested(Consumer consumer, String id, String declaration) {
            return RepositoryFixtures.required(
                consumer.write(NATIVE_MANIFEST, declaration), id, "jar", "--update", "--file", ARCHIVE, "--manifest",
                NATIVE_MANIFEST
            );
        }

        private static Execution launched(String id) {
            return CONSUMER.run(id, List.of("java", "--illegal-native-access=deny", "-jar", ARCHIVE));
        }
    }
}
