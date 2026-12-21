package eu.ciechanowiec.airness.it.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

/**
 * Repository-wide checks run only in the top-level project, so a plain aggregator above a governed module would let
 * the secret scan, the history checks and the managed-file check pass over the build in silence.
 */
@Tag("maven")
@ResourceLock("maven")
class UnownedAggregatorTest {

    private static final String AGGREGATOR = """
        <project xmlns="http://maven.apache.org/POM/4.0.0">
            <modelVersion>4.0.0</modelVersion>
            <groupId>org.sample</groupId>
            <artifactId>plain-aggregator</artifactId>
            <version>1</version>
            <packaging>pom</packaging>

            <modules>
                <module>service</module>
            </modules>
        </project>
        """;

    @Test
    void aPlainAggregatorAboveAGovernedModuleIsRefused() {
        assertEquals(1, Run.ROOT.status(), Run.ROOT::toString);
    }

    @Test
    void theRefusalNamesTheParentTheRootMustInherit() {
        assertTrue(
            Run.ROOT.matches(
                "top-level project org[.]sample:plain-aggregator inherits no Airness parent.*airness-parent"
            ),
            Run.ROOT::toString
        );
    }

    /**
     * The build every test reads, run once, when the first test reaches it.
     */
    private static final class Run {

        private static final Consumer CONSUMER = Consumer.copy("unowned-aggregator")
            .move("pom.xml", "service/pom.xml")
            .move("src", "service/src")
            .write("pom.xml", AGGREGATOR);
        private static final Execution ROOT = CONSUMER.maven("unowned_root", "validate");
    }
}
