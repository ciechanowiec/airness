package eu.ciechanowiec.airness.it.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.ConsumerSteps;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.Harness;
import eu.ciechanowiec.airness.it.PomEdits;
import java.nio.file.Files;
import java.nio.file.Path;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("maven")
@ResourceLock("maven")
class SbomInstallationTest {

    private static final String POM = "pom.xml";
    private static final String ARTIFACT = "<artifactId>consumer</artifactId>";
    private static final String BOM = "target/bom.json";
    private static final String CHECK = "sbom-check.py";
    private static final String NAME = "sbom-consumer";
    private static final String SKIP_TESTS = "-DskipTests";
    private static final String PACKAGE = "package";
    private static final String PUBLISHED = "org/sample/sbom-consumer/9.4.2/sbom-consumer-9.4.2-cyclonedx.json";

    private static final String DEPENDENCIES = """
            <dependencies>
                <dependency>
                    <groupId>org.apache.commons</groupId>
                    <artifactId>commons-text</artifactId>
                    <version>${commons-text.version}</version>
                    <scope>compile</scope>
                    <optional>true</optional>
                </dependency>
                <dependency>
                    <groupId>commons-codec</groupId>
                    <artifactId>commons-codec</artifactId>
                    <version>${commons-codec.version}</version>
                    <scope>runtime</scope>
                </dependency>
            </dependencies>
        """;

    @Test
    void packagingAndInstallationGenerateAnAttachedInventoryWhenTestsAreSkipped() {
        assertEquals(0, Run.INSTALL.status(), Run.INSTALL::toString);
    }

    @Test
    void theInheritedGeneratorRunsOnce() {
        assertTrue(Run.INSTALL.matches("cyclonedx:2[.]9[.]3:makeBom [(]airness-sbom[)]"), Run.INSTALL::toString);
    }

    @Test
    void jsonSchemaValidationRecognizesTheSchemaAnnotationKeywords() {
        assertFalse(Run.INSTALL.matches("Unknown keyword"), Run.INSTALL::toString);
    }

    @Test
    void jsonInventoryPreservesDependencyScopesRelationshipsAndPrivacy() {
        assertEquals(0, Run.INSTALL_CHECK.status(), Run.INSTALL_CHECK::toString);
    }

    @Test
    void installPublishesTheClassifiedJsonArtifact() {
        assertTrue(Run.INSTALLED, Run.INSTALL::toString);
    }

    @Test
    void deploymentToALocalRepositoryIncludesTheSbom() {
        assertEquals(0, Run.DEPLOY.status(), Run.DEPLOY::toString);
    }

    @Test
    void repeatedGenerationIsReproducible() {
        assertTrue(Run.REPRODUCIBLE, Run.DEPLOY::toString);
    }

    @Test
    void earlierPhasesStillWorkOfflineWithCachedDependencies() {
        assertEquals(0, Run.OFFLINE_COMPILE.status(), Run.OFFLINE_COMPILE::toString);
    }

    @Test
    void offlinePackagingCannotSilentlyOmitTheSbom() {
        assertEquals(1, Run.OFFLINE.status(), Run.OFFLINE::toString);
    }

    @Test
    void offlineRefusalNamesTheRepair() {
        assertTrue(Run.OFFLINE.matches("SBOM generation requires online Maven mode"), Run.OFFLINE::toString);
    }

    @Test
    void theNativeSkipFlagCannotBypassPackaging() {
        assertEquals(1, Run.SKIP.status(), Run.SKIP::toString);
    }

    @Test
    void theSkipRefusalNamesTheGenerator() {
        assertTrue(Run.SKIP.matches("Airness packaging requires an SBOM"), Run.SKIP::toString);
    }

    @Test
    void literalHarnessConfigurationResistsNativePropertyOverrides() {
        assertEquals(0, Run.OVERRIDE.status(), Run.OVERRIDE::toString);
    }

    @Test
    void attachmentRemainsEnabled() {
        assertTrue(Run.OVERRIDE.matches("attaching as sbom-consumer-9.4.2-cyclonedx.json"), Run.OVERRIDE::toString);
    }

    @Test
    void nativeScopePropertiesCannotNarrowTheInventory() {
        assertEquals(0, Run.OVERRIDE_CHECK.status(), Run.OVERRIDE_CHECK::toString);
    }

    @Test
    void aMissingInventoryFailsTheOutputCheck() {
        assertEquals(1, Run.MISSING.status(), Run.MISSING::toString);
    }

    @Test
    void aMissingInventoryHasAnActionableMessage() {
        assertTrue(Run.MISSING.matches("Missing SBOM"), Run.MISSING::toString);
    }

    /**
     * The builds every test reads and what each left behind, in the order each depends on the one before, run once,
     * when the first test reaches them.
     */
    private static final class Run {

        private static final Consumer CONSUMER = Consumer.copy(NAME)
            .edit(POM, pom -> ConsumerSteps.replaceFirst(pom, ARTIFACT, "<artifactId>sbom-consumer</artifactId>"))
            .edit(POM, pom -> pom.replace("</project>", "\n" + DEPENDENCIES + "</project>"))
            .edit(POM, pom -> PomEdits.declareProperty(pom, "commons-text.version", "1.14.0"))
            .edit(POM, pom -> PomEdits.declareProperty(pom, "commons-codec.version", "1.19.0"));
        private static final Path GENERATED = CONSUMER.directory().resolve(BOM);
        private static final Execution INSTALL = CONSUMER.maven("sbom_install", "clean", "install", SKIP_TESTS);
        private static final Execution INSTALL_CHECK = CONSUMER.check(
            "sbom_check_install", CHECK, GENERATED.toString(), NAME, CONSUMER.directory().toString()
        );
        private static final boolean INSTALLED = ConsumerSteps.sameContent(
            GENERATED, Harness.localRepository().resolve(PUBLISHED)
        );
        private static final Path FIRST = copied(Harness.scratch().resolve("first-bom.json"));
        private static final Path DEPLOYED = Harness.scratch().resolve("sbom-repository");
        private static final Execution DEPLOY = CONSUMER.maven(
            "sbom_deploy", "deploy", SKIP_TESTS, "-DaltDeploymentRepository=fixture::file://" + DEPLOYED
        );
        private static final boolean REPRODUCIBLE = ConsumerSteps.sameContent(FIRST, DEPLOYED.resolve(PUBLISHED));
        private static final Execution OFFLINE_COMPILE = CONSUMER.maven(
            "sbom_offline_compile", "test", "-o", SKIP_TESTS
        );
        private static final Execution OFFLINE = CONSUMER.maven(
            "sbom_offline", PACKAGE, "-o", SKIP_TESTS, "-Dairness.enforce=false"
        );
        private static final Execution SKIP = CONSUMER.maven("sbom_skip", PACKAGE, SKIP_TESTS, "-Dcyclonedx.skip=true");
        private static final Execution OVERRIDE = CONSUMER.maven(
            "sbom_override", PACKAGE, SKIP_TESTS, "-Dcyclonedx.skipAttach=true", "-DincludeCompileScope=false",
            "-DincludeProvidedScope=false", "-DincludeRuntimeScope=false", "-DoutputName=hidden",
            "-DincludeTestScope=true", "-DexcludeTypes=jar", "-DincludeBomSerialNumber=true"
        );
        private static final Execution OVERRIDE_CHECK = CONSUMER.check(
            "sbom_check_override", CHECK, GENERATED.toString(), NAME, CONSUMER.directory().toString()
        );
        private static final Execution MISSING = CONSUMER.delete(BOM)
            .maven("sbom_missing", "enforcer:enforce@airness-sbom-output", SKIP_TESTS);

        @SneakyThrows
        private static Path copied(Path target) {
            return Files.copy(GENERATED, target);
        }
    }
}
