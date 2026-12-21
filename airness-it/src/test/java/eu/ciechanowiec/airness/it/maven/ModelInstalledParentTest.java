package eu.ciechanowiec.airness.it.maven;

import static eu.ciechanowiec.airness.it.maven.ModelPolicyFixtures.POM;
import static eu.ciechanowiec.airness.it.maven.ModelPolicyFixtures.SETTINGS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.ConsumerSteps;
import eu.ciechanowiec.airness.it.Execution;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

/**
 * A consumer whose parent Maven resolves from the local repository rather than by a relative path.
 */
@Tag("maven")
@ResourceLock("maven")
class ModelInstalledParentTest {

    private static final String COMPANY = "<artifactId>company-parent</artifactId>";
    private static final String INSTALLED = "<artifactId>airness-model-policy-parent</artifactId>";

    @Test
    void anOrdinaryRepositoryResolvedParentRemainsValid() {
        assertEquals(0, Run.ORDINARY.status(), Run.ORDINARY::toString);
    }

    @Test
    void aRepositoryResolvedParentCannotOverrideTheHarness() {
        assertEquals(1, Run.OVERRIDE.status(), Run.OVERRIDE::toString);
    }

    @Test
    void theCachedParentPomIsNamed() {
        assertTrue(Run.OVERRIDE.matches("airness-model-policy-parent.*[.]pom"), Run.OVERRIDE::toString);
    }

    /**
     * The builds every test reads, each after the installation of its parent, run once, when the first test reaches
     * them.
     */
    private static final class Run {

        private static final String PARENT = ConsumerSteps.replaceFirst(
            ModelPolicyFixtures.parentOriginal(), COMPANY, INSTALLED
        );
        private static final Execution ORDINARY = build(
            PARENT, "model_install_parent", "model_installed_parent", SETTINGS
        );
        private static final Execution OVERRIDE = build(
            ModelPolicyFixtures.withFirstProperty(PARENT, "airness.enforce", "false"), "model_install_bad_parent",
            "model_installed_override", SETTINGS, ModelPolicyFixtures.SKIP_TESTS
        );

        // Installs the parent, then builds the child that names it without a relative path.
        @SneakyThrows
        private static Execution build(String parent, String installation, String id, String... arguments) {
            ModelPolicyFixtures.companyParent().write(POM, parent);
            ModelPolicyFixtures.installCompanyParent(installation);
            String child = ConsumerSteps.replaceFirst(ModelPolicyFixtures.childOriginal(), COMPANY, INSTALLED)
                .replaceFirst("<relativePath>.*?</relativePath>", "<relativePath/>");
            return ModelPolicyFixtures.consumer().write(POM, child).maven(id, arguments);
        }
    }
}
