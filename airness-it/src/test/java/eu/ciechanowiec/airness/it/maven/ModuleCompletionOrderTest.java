package eu.ciechanowiec.airness.it.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

/**
 * A gate bound or named after module-complete would run after the closing step judged the build, so the module is
 * refused at validate, before anything runs: a verify execution the project declares, and a node gate named on the
 * command line after verify, which Maven would run after the whole lifecycle.
 */
@Tag("maven")
@ResourceLock("maven")
class ModuleCompletionOrderTest {

    private static final String PLUGINS = """
            <build>
                <plugins>
                    <plugin>
                        <groupId>org.codehaus.mojo</groupId>
                        <artifactId>build-helper-maven-plugin</artifactId>
                        <executions>
                            <execution>
                                <id>late-step</id>
                                <phase>verify</phase>
                                <goals>
                                    <goal>maven-version</goal>
                                </goals>
                            </execution>
                        </executions>
                    </plugin>
                </plugins>
            </build>
        """;

    @Test
    void aGateBoundOrNamedAfterModuleCompletionFailsTheBuild() {
        assertEquals(1, Run.LATE.status(), Run.LATE::toString);
    }

    @Test
    void aNodeGateNamedAfterVerifyIsRefusedBeforeItRuns() {
        assertTrue(
            Run.LATE.matches("node-gate [(]node-gate-types[)] runs after airness:module-complete"), Run.LATE::toString
        );
    }

    @Test
    void theRefusalNamesTheInvocationThatRunsTheGoalInstead() {
        assertTrue(
            Run.LATE.matches("mvn airness:node-gate@node-gate-types verify[)], or run it in an invocation of its own"),
            Run.LATE::toString
        );
    }

    @Test
    void aVerifyExecutionTheProjectDeclaresIsRefused() {
        assertTrue(
            Run.LATE.matches(
                "build-helper-maven-plugin:maven-version [(]late-step[)] is a verify execution the project declares"
            ),
            Run.LATE::toString
        );
    }

    @Test
    void theRefusalComesAtValidateBeforeAnyTestRuns() {
        assertFalse(Run.LATE.matches("surefire:[^ ]+:test "), Run.LATE::toString);
    }

    /**
     * The build every test reads, run once, when the first test reaches it.
     */
    private static final class Run {

        private static final Consumer CONSUMER = Consumer.copy("completion-order")
            .edit("pom.xml", pom -> pom.replace("</project>", "\n" + PLUGINS + "</project>"));
        private static final Execution LATE = CONSUMER.maven(
            "completion_late", "verify", "airness:node-gate@node-gate-types"
        );
    }
}
