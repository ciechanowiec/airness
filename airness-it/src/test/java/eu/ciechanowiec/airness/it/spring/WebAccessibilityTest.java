package eu.ciechanowiec.airness.it.spring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.Harness;
import eu.ciechanowiec.airness.it.PomEdits;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("spring")
@ResourceLock("spring")
class WebAccessibilityTest {

    private static final String MAIN = "src/main/java/org/sample/";
    private static final String AUDIT_TEST = "src/test/java/org/sample/PageAccessibilityTest.java";
    private static final String AUDIT_GOAL = "airness:web-accessibility";
    private static final String FIXTURES = "spring/web-accessibility/";

    private static final String AUDIT_POM = """
        <project xmlns="http://maven.apache.org/POM/4.0.0">
            <modelVersion>4.0.0</modelVersion>

            <parent>
                <groupId>eu.ciechanowiec</groupId>
                <artifactId>airness-parent-spring-boot</artifactId>
                <version>@AIRNESS_VERSION@</version>
            </parent>

            <groupId>org.sample</groupId>
            <artifactId>web-accessibility-app</artifactId>
            <version>1.0.0</version>

            <properties>
                <airness.package.root>org.sample</airness.package.root>
            </properties>

            <dependencies>
                <dependency>
                    <groupId>org.springframework.boot</groupId>
                    <artifactId>spring-boot-starter</artifactId>
                    <scope>compile</scope>
                </dependency>
                <dependency>
                    <groupId>org.springframework.boot</groupId>
                    <artifactId>spring-boot-starter-test</artifactId>
                    <scope>test</scope>
                </dependency>
            </dependencies>
        </project>
        """;

    private static final String AUDIT_PACKAGE = """
        /**
         * Isolated consumer types used to exercise the inherited harness.
         */
        @NullMarked
        package org.sample;

        import org.jspecify.annotations.NullMarked;
        """;

    private static final String AUDIT_APPLICATION = """
        package org.sample;

        import org.springframework.boot.SpringApplication;
        import org.springframework.boot.autoconfigure.SpringBootApplication;

        /**
         * A real application whose pages a test audits for accessibility.
         */
        @SpringBootApplication(proxyBeanMethods = false)
        public final class Application {
            /**
             * Starts the application.
             *
             * @param arguments what the command line carried
             */
            static void main(String[] arguments) {
                SpringApplication.run(Application.class, arguments);
            }
        }
        """;

    @Test
    void aProjectMayNotAskTheAccessibilityRulesItsOwnQuestion() {
        assertEquals(1, Run.OWN_QUESTION.status(), Run.OWN_QUESTION::toString);
    }

    @Test
    void theRefusalNamesWhatToRunInstead() {
        assertTrue(Run.OWN_QUESTION.matches("AxeAudit[.]SCRIPT"), Run.OWN_QUESTION::toString);
    }

    @Test
    void theRefusalNamesTheVersionItWasPinnedBy() {
        assertTrue(Run.OWN_QUESTION.matches("AxeLibrary[.]rules"), Run.OWN_QUESTION::toString);
    }

    @Test
    void theRefusalNamesTheFileAndTheLine() {
        assertTrue(Run.OWN_QUESTION.matches("PageAccessibilityTest[.]java: line"), Run.OWN_QUESTION::toString);
    }

    @Test
    void askingThroughTheShippedAuditBreaksNoRule() {
        assertEquals(0, Run.THROUGH_HARNESS.status(), Run.THROUGH_HARNESS::toString);
    }

    @Test
    void theShippedAuditIsOnTheConsumerTestClasspath() {
        assertEquals(0, Run.RUNS.status(), Run.RUNS::toString);
    }

    /**
     * The builds every test reads, run once, in order, when the first test reaches them: the accessibility goal over
     * a test that writes the question to the rules itself, the shape three projects had each written separately,
     * then over the same test asking through the harness, which also reads the rules the Spring parent puts on the
     * consumer's test classpath, and finally that test run, once formatted as every case that reaches the lifecycle
     * is.
     */
    private static final class Run {

        private static final Consumer CONSUMER = Consumer.empty("web-accessibility-app")
            .write("pom.xml", PomEdits.ownMetadata(AUDIT_POM, "web-accessibility-app"))
            .write(MAIN + "package-info.java", AUDIT_PACKAGE).write(MAIN + "Application.java", AUDIT_APPLICATION)
            .copyFrom(Harness.fixture(FIXTURES + "own-question/PageAccessibilityTest.java"), AUDIT_TEST)
            .initialize().prepare("audit_assets", "--quiet", "airness:assets-sync");
        private static final Execution OWN_QUESTION = CONSUMER.maven("audit_own_question", AUDIT_GOAL);
        private static final Execution THROUGH_HARNESS = CONSUMER
            .copyFrom(Harness.fixture(FIXTURES + "through-harness/PageAccessibilityTest.java"), AUDIT_TEST)
            .maven("audit_through_harness", AUDIT_GOAL);
        private static final Execution RUNS = CONSUMER.prepare("audit_format", "process-resources", "-Pformat")
            .maven("audit_runs", "test");
    }
}
