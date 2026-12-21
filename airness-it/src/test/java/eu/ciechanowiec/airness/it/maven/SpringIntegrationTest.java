package eu.ciechanowiec.airness.it.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.ConsumerSteps;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.SpringFixtures;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("maven")
@ResourceLock("maven")
class SpringIntegrationTest {

    private static final String CONTEXT_TEST = "src/test/java/org/sample/ContextTest.java";
    private static final String CONTEXT_IT = "src/test/java/org/sample/ContextIT.java";

    private static final String PLUGIN = """
                    <plugin>
                        <groupId>org.apache.maven.plugins</groupId>
                        <artifactId>maven-failsafe-plugin</artifactId>
                    </plugin>
        """;

    @Test
    void springStartupEvidenceCanComeSolelyFromAnIntegrationTest() {
        assertEquals(0, Run.INTEGRATION.status(), Run.INTEGRATION::toString);
    }

    @Test
    void springRuntimeEvidenceIsCheckedAfterIntegrationTests() {
        assertTrue(
            Run.INTEGRATION.before("failsafe:[^ ]+:integration-test ", "airness:[^ ]+:spring-context "),
            Run.INTEGRATION::toString
        );
    }

    /**
     * The build every test reads, with the context test renamed into an integration test, run once, when the first
     * test reaches it.
     */
    private static final class Run {

        private static final Consumer APPLICATION = SpringFixtures.contextTest(
            SpringFixtures.application("failsafe-spring", "setup_failsafe_spring")
        );
        private static final Consumer CONSUMER = APPLICATION.move(CONTEXT_TEST, CONTEXT_IT)
            .edit(CONTEXT_IT, test -> test.replace("ContextTest", "ContextIT"))
            .edit("pom.xml", pom -> ConsumerSteps.replaceFirst(pom, "<plugins>\n", "<plugins>\n" + PLUGIN));
        private static final Execution INTEGRATION = CONSUMER.maven("integration_spring", "clean", "verify");
    }
}
