package eu.ciechanowiec.airness.it.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

// An aggregator holds no resource of its own, so each child module is checked for its ignored inputs by itself.
@Tag("repository")
@ResourceLock("repository")
class ReactorBuildInputsTest {

    private static final String PACKAGING = "$1    <packaging>pom</packaging>\n";
    private static final String MODULES = "\n    <modules>\n        <module>child</module>\n    </modules>\n$1";

    private static final String CHILD_INPUT = """
        Child runtime input
        """;

    private static final String CHILD_POM = """
        <project xmlns="http://maven.apache.org/POM/4.0.0">
            <modelVersion>4.0.0</modelVersion>

            <parent>
                <groupId>org.sample</groupId>
                <artifactId>consumer</artifactId>
                <version>9.4.2</version>
            </parent>

            <artifactId>child</artifactId>
        </project>
        """;

    @Test
    void childModulesAreCheckedIndependentlyOfTheAggregator() {
        assertEquals(1, Run.REACTOR.status(), Run.REACTOR::toString);
    }

    @Test
    void theChildModuleAndResourceAreIdentified() {
        assertTrue(
            Run.REACTOR.matches("child main resource: ignored build input child/src/main/resources/build/value[.]txt"),
            Run.REACTOR::toString
        );
    }

    /**
     * The build every test reads, run once, when the first test reaches it.
     */
    private static final class Run {

        private static final Consumer CONSUMER = Consumer.copy("reactor-build-inputs")
            .write("child/src/main/resources/build/value.txt", CHILD_INPUT).edit(
                "pom.xml", pom -> pom.replaceFirst("(<version>9[.]4[.]2</version>\n)", PACKAGING)
                    .replaceFirst("(\n {4}<scm>)", MODULES)
            ).write("child/pom.xml", CHILD_POM);
        private static final Execution REACTOR = CONSUMER.maven("inputs_reactor", "validate");
    }
}
