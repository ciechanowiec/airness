package eu.ciechanowiec.airness.it.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

// Report-only mode reports a finding and goes on, but it cannot turn a compilation failure into one.
@Tag("repository")
@ResourceLock("repository")
class ReportOnlyBoundariesTest {

    private static final String REPORT_ONLY = "-Dairness.enforce=false";

    private static final String BROKEN = """
        package org.sample;

        final class Broken {
            this is not Java
        }
        """;

    private static final String FAILING_TEST = """
        package org.sample;

        import static org.junit.jupiter.api.Assertions.assertEquals;

        import org.junit.jupiter.api.Test;

        class ExampleTest {

            @Test
            void reportsFailure() {
                assertEquals(2, new Example().value());
            }
        }
        """;

    @Test
    void compilationFailureRemainsFatal() {
        assertEquals(1, Run.COMPILATION.status(), Run.COMPILATION::toString);
    }

    @Test
    void theFatalCompilerFailureIsVisible() {
        assertTrue(Run.COMPILATION.matches("COMPILATION ERROR|BUILD FAILURE"), Run.COMPILATION::toString);
    }

    @Test
    void aTestFindingRemainsReportableWithoutStoppingLaterChecks() {
        assertEquals(0, Run.TEST.status(), Run.TEST::toString);
    }

    @Test
    void theFailedTestRemainsVisible() {
        assertTrue(Run.TEST.matches("Failures: 1"), Run.TEST::toString);
    }

    @Test
    void laterCurrentBuildEvidenceStillExecutes() {
        assertTrue(
            Run.TEST.matches("airness:[^ ]+:coverage-evidence \\(airness-coverage-evidence\\)"), Run.TEST::toString
        );
    }

    /**
     * The builds every test reads, each of a consumer of its own, run once when the first test reaches them.
     */
    private static final class Run {

        private static final Execution COMPILATION = Consumer.copy("report-only-compilation")
            .write("src/main/java/org/sample/Broken.java", BROKEN)
            .maven("compilation_report_only", "clean", "verify", REPORT_ONLY);
        private static final Execution TEST = Consumer.copy("report-only-test")
            .write("src/test/java/org/sample/ExampleTest.java", FAILING_TEST)
            .maven("test_report_only", "clean", "verify", REPORT_ONLY);
    }
}
