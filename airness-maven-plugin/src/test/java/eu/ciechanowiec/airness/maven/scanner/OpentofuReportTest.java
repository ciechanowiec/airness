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

class OpentofuReportTest {

    private static final String PARSE_ERROR = """

        Error: Unclosed configuration block

          on infra/broken.tf line 1, in resource "x":
           1: resource "x" {

        There is no closing brace for this block before the end of the file.
        """;
    private static final Path MODULE = Path.of("infra/live");

    @Test
    @SneakyThrows
    void reportsEveryUnformattedFile() {
        assertEquals(
            List.of(
                "infra/live/main.tf: not in the canonical OpenTofu format; run tofu fmt",
                "variables.tf: not in the canonical OpenTofu format; run tofu fmt"
            ),
            OpentofuReport.format(OpentofuReport.UNFORMATTED, "infra/live/main.tf\nvariables.tf\n", "")
        );
        assertEquals(List.of(), OpentofuReport.format(0, "", ""));
    }

    @Test
    @SneakyThrows
    void reportsAFileTheFormatterCouldNotParse() {
        assertEquals(
            List.of("infra/broken.tf:1: Unclosed configuration block"), OpentofuReport.format(2, "", PARSE_ERROR)
        );
    }

    @Test
    void refusesAFormatExitThatDisagreesWithTheOutput() {
        assertThrows(IOException.class, () -> OpentofuReport.format(0, "main.tf\n", ""));
        assertThrows(IOException.class, () -> OpentofuReport.format(OpentofuReport.UNFORMATTED, "", ""));
        assertThrows(IOException.class, () -> OpentofuReport.format(2, "", "no error printed\n"));
        assertThrows(IOException.class, () -> OpentofuReport.format(1, "", ""));
    }

    @Test
    void namesTheModuleOfAnErrorWithoutALocation() {
        String log = """
            Initializing provider plugins...

            Error: Provider dependency changes detected

            Changes to the required provider dependencies were detected, but the lock
            file is read-only.

            Error: Failed to query available provider packages
            """;

        assertEquals(
            List.of(
                "infra/live: Provider dependency changes detected",
                "infra/live: Failed to query available provider packages"
            ),
            OpentofuReport.errors(MODULE, log)
        );
        assertEquals(List.of(), OpentofuReport.errors(MODULE, "Initializing the backend...\n"));
    }

    @Test
    @SneakyThrows
    void reportsEveryValidationDiagnosticWithItsLocation(@TempDir Path directory) {
        Path report = Files.writeString(
            directory.resolve("validate.json"),
            """
                {"valid": false, "error_count": 1, "warning_count": 1, "diagnostics": [
                  {"severity": "error", "summary": "Reference to undeclared input variable",
                   "detail": "An input variable with the name \\"missing\\"\\nhas not been declared.",
                   "range": {"filename": "main.tf", "start": {"line": 2, "column": 11}}},
                  {"severity": "warning", "summary": "Deprecated provider"}
                ]}
                """
        );

        assertEquals(
            List.of(
                "infra/live/main.tf:2: error: Reference to undeclared input variable: An input variable with the"
                    + " name \"missing\" has not been declared.",
                "infra/live: warning: Deprecated provider"
            ),
            OpentofuReport.diagnostics(MODULE, 1, report)
        );
    }

    @Test
    @SneakyThrows
    void refusesAValidationReportThatDisagreesWithTheExitOrIsMalformed(@TempDir Path directory) {
        Path valid = Files.writeString(directory.resolve("valid.json"), "{\"valid\": true, \"diagnostics\": []}");
        assertEquals(List.of(), OpentofuReport.diagnostics(MODULE, 0, valid));
        assertThrows(IOException.class, () -> OpentofuReport.diagnostics(MODULE, 1, valid));

        Path missing = Files.writeString(directory.resolve("missing.json"), "{\"diagnostics\": []}");
        assertThrows(IOException.class, () -> OpentofuReport.diagnostics(MODULE, 0, missing));

        Path unnamed = Files.writeString(
            directory.resolve("unnamed.json"), "{\"valid\": false, \"diagnostics\": [{\"severity\": \"error\"}]}"
        );
        assertThrows(IOException.class, () -> OpentofuReport.diagnostics(MODULE, 1, unnamed));
    }
}
