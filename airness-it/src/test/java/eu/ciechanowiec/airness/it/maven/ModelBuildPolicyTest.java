package eu.ciechanowiec.airness.it.maven;

import static eu.ciechanowiec.airness.it.maven.ModelPolicyFixtures.POM;
import static eu.ciechanowiec.airness.it.maven.ModelPolicyFixtures.SETTINGS;
import static eu.ciechanowiec.airness.it.maven.ModelPolicyFixtures.SKIP_TESTS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.ConsumerSteps;
import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("maven")
@ResourceLock("maven")
class ModelBuildPolicyTest {

    private static final String PROJECT_END = "</project>";

    // A project profile of the format id, active by default, would switch the tree comparisons off on every build
    // without anyone asking for formatting, so the id is the harness's alone.
    private static final String FORMAT_PROFILE = "<profiles><profile><id>format</id><activation>"
        + "<activeByDefault>true</activeByDefault></activation></profile></profiles>";

    // The reactive stack is refused where the project declares it, in a profile nobody activates too, and report-only
    // mode does not soften a preflight refusal.
    private static final String REACTIVE_PROFILE = "<profiles><profile><id>reactive</id><dependencies><dependency>"
        + "<groupId>org.springframework.boot</groupId>"
        + "<artifactId>spring-boot-starter-webflux</artifactId><version>4.2.0</version>"
        + "</dependency></dependencies></profile></profiles>";

    // The Git configuration the tests read is the harness's, so a consumer that names its own is refused.
    private static final String GIT_ENVIRONMENT = "<build><plugins><plugin><groupId>org.apache.maven.plugins</groupId>"
        + "<artifactId>maven-surefire-plugin</artifactId><configuration>"
        + "<environmentVariables><GIT_CONFIG_GLOBAL>/elsewhere</GIT_CONFIG_GLOBAL>"
        + "</environmentVariables></configuration></plugin></plugins></build>";

    private static final String UNBOUND_TESTS = "<build><plugins><plugin><groupId>org.apache.maven.plugins</groupId>"
        + "<artifactId>maven-surefire-plugin</artifactId><executions><execution>"
        + "<id>default-test</id><phase>none</phase>"
        + "</execution></executions></plugin></plugins></build>";

    @Test
    void aProjectProfileCannotReuseTheFormatId() {
        assertEquals(1, Run.FORMAT.status(), Run.FORMAT::toString);
    }

    @Test
    void theReusedProfileIdIsIdentified() {
        assertTrue(Run.FORMAT.matches("Remove child profile format"), Run.FORMAT::toString);
    }

    @Test
    void aDeclaredReactiveStarterIsRefusedEvenInReportOnlyMode() {
        assertEquals(1, Run.REACTIVE.status(), Run.REACTIVE::toString);
    }

    @Test
    void theRefusalNamesTheStarterAndItsReplacement() {
        assertTrue(
            Run.REACTIVE.matches(
                "Remove org[.]springframework[.]boot:spring-boot-starter-webflux; Airness runs work on virtual threads"
            ),
            Run.REACTIVE::toString
        );
    }

    @Test
    void aConsumerCannotNameItsOwnTestGitConfiguration() {
        assertEquals(1, Run.GIT.status(), Run.GIT::toString);
    }

    @Test
    void theRenamedGitConfigurationIsIdentified() {
        assertTrue(Run.GIT.matches("maven-surefire-plugin configuration GIT_CONFIG_GLOBAL"), Run.GIT::toString);
    }

    @Test
    void theDefaultTestExecutionCannotBeUnbound() {
        assertEquals(1, Run.TEST_PHASE.status(), Run.TEST_PHASE::toString);
    }

    @Test
    void theChangedTestPhaseIsIdentified() {
        assertTrue(Run.TEST_PHASE.matches("default-test.*phase"), Run.TEST_PHASE::toString);
    }

    @Test
    void javaUnderTheGenericParentIsRefusedWithTheJavaParentNamed() {
        assertTrue(
            Run.TEST_PHASE.matches("has Java sources but does not inherit eu[.]ciechanowiec:airness-parent-java"),
            Run.TEST_PHASE::toString
        );
    }

    /**
     * The builds every test reads, each from the consumer's own project file, run once, when the first test reaches
     * them.
     */
    private static final class Run {

        private static final Consumer CONSUMER = ModelPolicyFixtures.consumer();
        private static final Execution FORMAT = CONSUMER.write(POM, appended(FORMAT_PROFILE))
            .maven("model_format_profile", SETTINGS, SKIP_TESTS);
        private static final Execution REACTIVE = CONSUMER.write(POM, appended(REACTIVE_PROFILE))
            .maven("model_reactive", SETTINGS, SKIP_TESTS, "-Dairness.enforce=false");
        private static final Execution GIT = CONSUMER.write(POM, appended(GIT_ENVIRONMENT))
            .maven("model_git_environment", SETTINGS, SKIP_TESTS);
        // The same run names the generic parent, which a module holding Java may not inherit on its own: both model
        // problems are reported together, so the refusal is proved without a run of its own.
        private static final String GENERIC = ConsumerSteps.replaceFirst(
            appended(UNBOUND_TESTS), "<artifactId>airness-parent-java</artifactId>",
            "<artifactId>airness-parent</artifactId>"
        );
        private static final Execution TEST_PHASE = CONSUMER.write(POM, GENERIC).maven("model_test_phase", SETTINGS);

        private static String appended(String block) {
            return ConsumerSteps.replaceFirst(ModelPolicyFixtures.original(), PROJECT_END, block + PROJECT_END);
        }
    }
}
