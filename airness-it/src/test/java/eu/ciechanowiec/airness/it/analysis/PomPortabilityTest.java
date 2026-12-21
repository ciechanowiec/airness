package eu.ciechanowiec.airness.it.analysis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

// Declarations that build differently by machine or reach outside the repository, each in the template consumer.
@Tag("analysis")
@ResourceLock("analysis")
class PomPortabilityTest {

    private static final String PORTABILITY_BLOCKS = """

            <build>
                <sourceDirectory>source</sourceDirectory>
            </build>

            <reporting>
                <excludeDefaults>true</excludeDefaults>
            </reporting>

            <profiles>
                <profile>
                    <id>default</id>
                    <activation>
                        <activeByDefault>true</activeByDefault>
                    </activation>
                </profile>
                <profile>
                    <id>far</id>
                    <modules>
                        <module>../outside</module>
                    </modules>
                </profile>
            </profiles>
        """;

    @Test
    void machineDependentDeclarationsFailValidation() {
        assertEquals(1, Run.PORTABILITY.status(), Run.PORTABILITY::toString);
    }

    @Test
    void aProfileActiveByDefaultIsNamed() {
        assertTrue(Run.PORTABILITY.matches("profile default is active by default"), Run.PORTABILITY::toString);
    }

    @Test
    void siteReportingIsNamed() {
        assertTrue(Run.PORTABILITY.matches("<reporting>"), Run.PORTABILITY::toString);
    }

    @Test
    void aMovedSourceDirectoryIsNamed() {
        assertTrue(Run.PORTABILITY.matches("<build> moves sourceDirectory source"), Run.PORTABILITY::toString);
    }

    @Test
    void aModuleOutsideTheRepositoryIsNamed() {
        assertTrue(
            Run.PORTABILITY.matches("module [.][.]/outside lies outside the repository"),
            Run.PORTABILITY::toString
        );
    }

    /**
     * The build every test reads, run once, when the first test reaches it.
     */
    private static final class Run {

        private static final Execution PORTABILITY = Consumer.copy("pom-portability").edit(
            "pom.xml",
            pom -> pom.replaceFirst(
                Pattern.quote("\n</project>"), Matcher.quoteReplacement(PORTABILITY_BLOCKS + "</project>")
            )
        ).maven("pom_portability", "validate");
    }
}
