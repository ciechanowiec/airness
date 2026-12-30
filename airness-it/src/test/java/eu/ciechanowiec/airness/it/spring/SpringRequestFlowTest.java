package eu.ciechanowiec.airness.it.spring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.Harness;
import eu.ciechanowiec.airness.it.SpringFixtures;
import java.nio.file.Files;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("spring")
@ResourceLock("spring")
class SpringRequestFlowTest {

    @Test
    void aRequestThatReachesADangerousCallFailsTheBuild() {
        assertEquals(1, Run.CHECKED.status(), Run.CHECKED::toString);
    }

    @Test
    void everyMarkedLineIsReportedUnderThePatternItNames() {
        assertEquals(
            List.of(), Run.marked().stream().filter(marked -> !Run.CHECKED.matches(marked)).toList(),
            Run.CHECKED::toString
        );
    }

    // The class stands in src/main/java, so its name takes no check from it.
    @Test
    void aPathMadeInAnotherClassIsReportedWhereItIsMade() {
        assertEquals(1, Run.CHECKED.count("ERROR.*StorageTest[.]java:.*PATH_TRAVERSAL_IN"), Run.CHECKED::toString);
    }

    @Test
    void theSafeCounterpartsAreNotReported() {
        assertFalse(Run.CHECKED.matches("ERROR.*AcceptedFlows"), Run.CHECKED::toString);
    }

    @Test
    void anExpressionATestWritesIsNotReported() {
        assertFalse(Run.CHECKED.matches("ERROR.*GuardTest"), Run.CHECKED::toString);
    }

    /**
     * SpotBugs over a Spring application that holds the planted flows and their safe counterparts, compiled first
     * without enforcement, because the fixtures break rules of the compiler on purpose, run once, when the first test
     * reaches it.
     */
    private static final class Run {

        private static final String MAIN = "src/main/java/org/sample/";
        private static final String TEST = "src/test/java/org/sample/";
        private static final String FIXTURES = "spring/request-flow/";
        private static final String DEPENDENCY = """
                    <dependency>
                        <groupId>org.springframework</groupId>
                        <artifactId>spring-jdbc</artifactId>
                        <scope>compile</scope>
                    </dependency>
                    <dependency>
                        <groupId>org.thymeleaf</groupId>
                        <artifactId>thymeleaf</artifactId>
                        <scope>compile</scope>
                    </dependency>
            """;
        private static final Pattern MARKER = Pattern.compile("; // ([A-Z_0-9]+)$");

        private static final Consumer CONSUMER = SpringFixtures.application("request-flow", "request_flow_assets")
            .edit("pom.xml", pom -> pom.replaceFirst(" {4}</dependencies>", DEPENDENCY + "    </dependencies>"))
            .copyFrom(Harness.fixture(FIXTURES + "ReportedFlows.java"), MAIN + "ReportedFlows.java")
            .copyFrom(Harness.fixture(FIXTURES + "AcceptedFlows.java"), MAIN + "AcceptedFlows.java")
            .copyFrom(Harness.fixture(FIXTURES + "StorageTest.java"), MAIN + "StorageTest.java")
            .copyFrom(Harness.fixture(FIXTURES + "GuardTest.java"), TEST + "GuardTest.java")
            .prepare("request_flow_compile", "test-compile", "-Dairness.enforce=false");
        private static final Execution CHECKED = CONSUMER.maven("request_flow_checked", "spotbugs:check");

        // Each marked line as the pattern its finding matches in the log.
        @SneakyThrows
        static List<String> marked() {
            List<String> lines = Files.readAllLines(Harness.fixture(FIXTURES + "ReportedFlows.java"));
            return IntStream.range(0, lines.size()).boxed().flatMap(
                index -> MARKER.matcher(lines.get(index)).results().map(
                    marker -> "ReportedFlows[.]java:\\[line " + (index + 1) + "\\].*" + marker.group(1)
                )
            ).toList();
        }
    }
}
