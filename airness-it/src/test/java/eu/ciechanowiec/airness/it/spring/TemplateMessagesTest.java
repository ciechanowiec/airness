package eu.ciechanowiec.airness.it.spring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.PomEdits;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("spring")
@ResourceLock("spring")
class TemplateMessagesTest {

    private static final String MAIN = "src/main/java/org/sample/";
    private static final String RESOURCES = "src/main/resources/";
    private static final String MESSAGES = RESOURCES + "messages.properties";
    private static final String MESSAGES_GOAL = "airness:spring-template-messages";
    private static final String TEST = "test";
    private static final String NEXT = "browse.next=Next page\n";

    private static final String MESSAGE_POM = """
        <project xmlns="http://maven.apache.org/POM/4.0.0">
            <modelVersion>4.0.0</modelVersion>

            <parent>
                <groupId>eu.ciechanowiec</groupId>
                <artifactId>airness-parent-spring-boot</artifactId>
                <version>@AIRNESS_VERSION@</version>
            </parent>

            <groupId>org.sample</groupId>
            <artifactId>template-message-app</artifactId>
            <version>1.0.0</version>

            <properties>
                <airness.package.root>org.sample</airness.package.root>
            </properties>

            <dependencies>
                <dependency>
                    <groupId>org.springframework.boot</groupId>
                    <artifactId>spring-boot-starter-thymeleaf</artifactId>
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

    private static final String MESSAGE_APPLICATION = """
        package org.sample;

        import org.springframework.boot.SpringApplication;
        import org.springframework.boot.autoconfigure.SpringBootApplication;

        /**
         * A real application whose template is intentionally not rendered by its test.
         */
        @SpringBootApplication(proxyBeanMethods = false)
        public final class Application {
            /**
             * Starts the application whose ready context supplies message evidence.
             *
             * @param arguments the startup arguments
             */
            static void main(String[] arguments) {
                SpringApplication.run(Application.class, arguments);
            }
        }
        """;

    private static final String MESSAGE_PACKAGE = """
        /**
         * A real application supplying template-message evidence.
         */
        @NullMarked
        package org.sample;

        import org.jspecify.annotations.NullMarked;
        """;

    private static final String MESSAGE_APPLICATION_TEST = """
        package org.sample;

        import static org.junit.jupiter.api.Assertions.assertEquals;

        import org.junit.jupiter.api.Test;
        import org.springframework.boot.test.context.SpringBootTest;
        import org.springframework.boot.availability.ApplicationAvailability;
        import org.springframework.boot.availability.ReadinessState;
        import org.springframework.test.context.TestConstructor;

        @SpringBootTest(
            classes = Application.class,
            webEnvironment = SpringBootTest.WebEnvironment.NONE,
            useMainMethod = SpringBootTest.UseMainMethod.ALWAYS
        )
        @TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
        class ApplicationTest {
            private final ApplicationAvailability availability;

            ApplicationTest(ApplicationAvailability availability) {
                this.availability = availability;
            }

            @Test
            void reachesReadyWithoutRenderingTheTemplate() {
                assertEquals(ReadinessState.ACCEPTING_TRAFFIC, this.availability.getReadinessState());
            }
        }
        """;

    private static final String MESSAGE_PAGE = """
        <!DOCTYPE html>
        <html lang="en" xmlns:th="http://www.thymeleaf.org">
        <body><p th:text="#{browse.more}">More</p></body>
        </html>
        """;

    @Test
    void oneMessageBundleHasNoParityDisagreement() {
        assertEquals(0, Run.PARITY_ALONE.status(), Run.PARITY_ALONE::toString);
    }

    @Test
    void theBoundMessageGoalRejectsAnUnrenderedMissingKey() {
        assertEquals(1, Run.MISSING.status(), Run.MISSING::toString);
    }

    @Test
    void missingMessagesNameTheTemplateAndKey() {
        assertTrue(
            Run.MISSING.matches("templates/page[.]html.*browse[.]more.*missing from base"), Run.MISSING::toString
        );
    }

    @Test
    void messageReportOnlyPreservesTheFindingWithoutEnforcement() {
        assertEquals(0, Run.REPORT_ONLY.status(), Run.REPORT_ONLY::toString);
    }

    @Test
    void messageReportOnlyStillNamesTheMissingKey() {
        assertTrue(Run.REPORT_ONLY.matches("browse[.]more.*missing from base"), Run.REPORT_ONLY::toString);
    }

    @Test
    void aCurrentSuccessSupersedesStaleMissingMessageEvidence() {
        assertEquals(0, Run.SUPPLIED.status(), Run.SUPPLIED::toString);
    }

    @Test
    void theOrdinarySourceWasActuallyChecked() {
        assertTrue(Run.SUPPLIED.matches("1 checked lookup[(]s[)], 0 unassessed"), Run.SUPPLIED::toString);
    }

    @Test
    void unsupportedResolutionIsNotGuessedToBeMissing() {
        assertEquals(0, Run.UNASSESSED.status(), Run.UNASSESSED::toString);
    }

    @Test
    void unsupportedResolutionIsExplicitlyReported() {
        assertTrue(Run.UNASSESSED.matches("Unassessed template messages.*classpath HTML"), Run.UNASSESSED::toString);
    }

    /**
     * The builds every test reads, run once, in order, when the first test reaches them, of an application that
     * starts while its template names a literal message key no bundle defines: the parity goal alone, the bound
     * message goal enforcing and then report-only, the same goal once the bundle supplies the key, and once more
     * with the key gone and the templates resolved from outside the classpath.
     */
    private static final class Run {

        private static final Consumer CONSUMER = Consumer.empty("template-message-app")
            .write("pom.xml", PomEdits.ownMetadata(MESSAGE_POM, "template-message-app"))
            .write(MAIN + "Application.java", MESSAGE_APPLICATION).write(MAIN + "package-info.java", MESSAGE_PACKAGE)
            .write("src/test/java/org/sample/ApplicationTest.java", MESSAGE_APPLICATION_TEST)
            .write(RESOURCES + "templates/page.html", MESSAGE_PAGE).write(MESSAGES, NEXT).initialize()
            .prepare("message_assets", "--quiet", "airness:assets-sync")
            .prepare("message_format", "process-resources", "-Pformat")
            .commit(
                "test(it): create a template message consumer",
                "The application starts but its template contains an undefined literal message key."
            );
        private static final Execution PARITY_ALONE = CONSUMER.maven("message_parity_alone", "airness:message-parity");
        private static final Execution MISSING = CONSUMER.maven("message_missing", "clean", TEST, MESSAGES_GOAL);
        private static final Execution REPORT_ONLY = CONSUMER.maven(
            "message_report_only", TEST, MESSAGES_GOAL, "-Dairness.enforce=false"
        );
        private static final Execution SUPPLIED = CONSUMER.write(MESSAGES, NEXT + "browse.more=More\n")
            .maven("message_supplied", TEST, MESSAGES_GOAL);
        private static final Execution UNASSESSED = CONSUMER.write(MESSAGES, NEXT)
            .write(RESOURCES + "application.properties", "spring.thymeleaf.prefix=file:/outside-scope/\n")
            .maven("message_unassessed", TEST, MESSAGES_GOAL);
    }
}
