package eu.ciechanowiec.airness.it.maven;

import static eu.ciechanowiec.airness.it.maven.ModelPolicyFixtures.SETTINGS;
import static eu.ciechanowiec.airness.it.maven.ModelPolicyFixtures.SKIP_TESTS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.PomEdits;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

/**
 * A consumer whose parent is a company parent beside it, outside the reactor, which inherits the harness in turn.
 */
@Tag("maven")
@ResourceLock("maven")
class ModelParentTest {

    private static final String TEXT_VERSION = "commons-text.version";

    @Test
    void anOrdinaryParentOutsideTheReactorRemainsValid() {
        assertEquals(0, Run.VALID.status(), Run.VALID::toString);
    }

    @Test
    void aVersionPropertyTheProjectsOwnParentDeclaresIsAccepted() {
        assertEquals(0, Run.PARENT_VERSION.status(), Run.PARENT_VERSION::toString);
    }

    @Test
    void inheritedAirnessEnforceIsRefusedOutsideTheReactor() {
        assertEquals(1, Run.ENFORCE.status(), Run.ENFORCE::toString);
    }

    @Test
    void theOffendingParentPomIsIdentified() {
        assertTrue(Run.ENFORCE.matches("company-parent/pom[.]xml"), Run.ENFORCE::toString);
    }

    /**
     * The builds every test reads, each from the project files of the parent and the child it writes first, run
     * once, when the first test reaches them.
     */
    private static final class Run {

        private static final Execution VALID = ModelPolicyFixtures.withProjects(
            ModelPolicyFixtures.parentOriginal(), ModelPolicyFixtures.childOriginal()
        ).maven("model_valid_parent", SETTINGS);
        private static final String CHILD = ModelPolicyFixtures.propertyVersioned(
            ModelPolicyFixtures.childOriginal(), TEXT_VERSION
        );
        private static final Execution PARENT_VERSION = ModelPolicyFixtures.withProjects(managedParent(), CHILD)
            .maven("model_parent_version", SETTINGS, SKIP_TESTS);
        private static final Execution ENFORCE = ModelPolicyFixtures.inheriting("airness.enforce", "false")
            .maven("parent_airness.enforce", SETTINGS, SKIP_TESTS);

        // A version property the project's own parent declares counts as the project's, outside the reactor too.
        private static String managedParent() {
            String managed = ModelPolicyFixtures.propertyVersioned(ModelPolicyFixtures.parentOriginal(), TEXT_VERSION)
                .replaceFirst(
                    "(?s)(<dependencies>.*</dependencies>)", "<dependencyManagement>$1</dependencyManagement>"
                );
            return PomEdits.declareProperty(managed, TEXT_VERSION, "1.14.0");
        }
    }
}
