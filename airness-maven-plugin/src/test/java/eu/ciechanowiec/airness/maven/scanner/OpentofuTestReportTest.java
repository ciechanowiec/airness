package eu.ciechanowiec.airness.maven.scanner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A failed test is a finding at its line, and a report that explains nothing is a failure of the scan.
 */
class OpentofuTestReportTest {

    private static final Path MODULE = Path.of("infra/live");
    private static final String TARGETING = "Resource targeting is in effect";
    private static final String PASSED = "{\"test_summary\":{\"status\":\"pass\",\"passed\":1,\"failed\":0}}\n";
    private static final String FAILED = "{\"test_summary\":{\"status\":\"fail\",\"passed\":0,\"failed\":1}}\n";

    @Test
    @SneakyThrows
    void reportsAFailedAssertionWithItsLocation(@TempDir Path directory) {
        Path report = Files.writeString(
            directory.resolve("failed.json"),
            """
                {"type":"version","tofu":"1.13.11"}
                {"type":"diagnostic","diagnostic":{"severity":"error","summary":"Test assertion failed",\
                "detail":"not doubled","range":{"filename":"tests/a.tftest.hcl","start":{"line":5}}}}
                {"type":"test_summary","test_summary":{"status":"fail","passed":1,"failed":1}}
                """
        );

        assertEquals(
            List.of("infra/live/tests/a.tftest.hcl:5: error: Test assertion failed: not doubled"),
            OpentofuTestReport.read(report).findings(MODULE, 1)
        );
        assertThrows(IOException.class, () -> OpentofuTestReport.read(report).findings(MODULE, 0));
    }

    @Test
    @SneakyThrows
    void passesTestsThatRanAndRefusesTestFilesThatRunNothing(@TempDir Path directory) {
        Path passed = Files.writeString(
            directory.resolve("passed.json"), "{\"test_summary\":{\"status\":\"pass\",\"passed\":2,\"failed\":0}}\n"
        );
        Path idle = Files.writeString(
            directory.resolve("idle.json"), "{\"test_summary\":{\"status\":\"pass\",\"passed\":0,\"failed\":0}}\n"
        );

        assertEquals(List.of(), OpentofuTestReport.read(passed).findings(MODULE, 0));
        assertEquals(
            List.of("infra/live: its test files hold no run block, so they test nothing"),
            OpentofuTestReport.read(idle).findings(MODULE, 0)
        );
    }

    @Test
    @SneakyThrows
    void refusesATestReportThatExplainsNoFailureOrIsMalformed(@TempDir Path directory) {
        Path empty = Files.writeString(directory.resolve("empty.json"), "");
        Path broken = Files.writeString(directory.resolve("broken.json"), "panic: runtime error\n");

        assertThrows(IOException.class, () -> OpentofuTestReport.read(empty).findings(MODULE, 1));
        assertThrows(IOException.class, () -> OpentofuTestReport.read(empty).findings(MODULE, 0));
        assertThrows(IOException.class, () -> OpentofuTestReport.read(broken).findings(MODULE, 1));
        Path list = Files.writeString(directory.resolve("list.json"), "[]\n");
        assertThrows(IOException.class, () -> OpentofuTestReport.read(list).findings(MODULE, 1));
    }

    @Test
    @SneakyThrows
    void passesOverTheWarningThatARunBlockTargetsResources(@TempDir Path directory) {
        Path report = Files.writeString(directory.resolve("a.json"), diagnostic("warning", TARGETING) + PASSED);

        assertEquals(List.of(), OpentofuTestReport.read(report).findings(MODULE, 0));
    }

    @Test
    @SneakyThrows
    void reportsEveryOtherWarningOfAPassingRun(@TempDir Path directory) {
        Path report = Files.writeString(
            directory.resolve("a.json"),
            diagnostic("warning", TARGETING) + diagnostic("warning", "Argument is deprecated")
                + diagnostic("warning", "Applied changes may be incomplete") + PASSED
        );

        assertEquals(
            List.of(
                "infra/live: warning: Argument is deprecated: why",
                "infra/live: warning: Applied changes may be incomplete: why"
            ),
            OpentofuTestReport.read(report).findings(MODULE, 0)
        );
    }

    @Test
    @SneakyThrows
    void reportsAnErrorThatSharesTheSummaryOfTheTargetingWarning(@TempDir Path directory) {
        Path report = Files.writeString(directory.resolve("a.json"), diagnostic("error", TARGETING) + FAILED);

        assertEquals(
            List.of("infra/live: error: Resource targeting is in effect: why"),
            OpentofuTestReport.read(report).findings(MODULE, 1)
        );
    }

    @Test
    @SneakyThrows
    void refusesAFailedRunThatOnlyTheTargetingWarningAccompanies(@TempDir Path directory) {
        Path report = Files.writeString(directory.resolve("a.json"), diagnostic("warning", TARGETING) + FAILED);

        assertThrows(IOException.class, () -> OpentofuTestReport.read(report).findings(MODULE, 1));
    }

    private static String diagnostic(String severity, String summary) {
        return "{\"diagnostic\":{\"severity\":\"%s\",\"summary\":\"%s\",\"detail\":\"why\"}}%n"
            .formatted(severity, summary);
    }
}
