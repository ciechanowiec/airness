package eu.ciechanowiec.airness.maven.scanner;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Every module is initialized, a root module is validated, and one that holds tests is tested once it is valid.
 */
class OpentofuModulesTest {

    private static final Path LIVE = Path.of("infra/live");
    private static final Path SIZE = Path.of("infra/size");
    private static final Path ROOT = Path.of("");
    private static final String VALID = "{\"valid\": true, \"diagnostics\": []}\n";
    private static final String INVALID
        = "{\"valid\": false, \"diagnostics\": [{\"severity\": \"error\", \"summary\": \"Unknown variable\"}]}\n";
    private static final String PASSED = "{\"test_summary\": {\"status\": \"pass\", \"passed\": 1}}\n";

    private final Path directory;
    private final List<String> commands;

    OpentofuModulesTest(@TempDir Path directory) {
        this.directory = directory;
        this.commands = new ArrayList<>();
    }

    // Answers each operation, or an operation in one module, with an exit code and what it prints.
    private OpentofuModules modules(
        Map<String, Map.Entry<Integer, String>> answers, List<Path> roots, List<Path> tested
    ) {
        OpentofuRun run = new OpentofuRun(
            this.directory, (operation, module) -> List.of(operation, module.toString()),
            (command, output) -> {
                this.commands.add(String.join(" ", command).strip());
                Map.Entry<Integer, String> answer = answers.getOrDefault(
                    command.getFirst(), Map.entry(0, "")
                );
                Files.writeString(output, answer.getValue());
                Files.writeString(output.resolveSibling(output.getFileName() + ".log"), "");
                return answer.getKey();
            }
        );
        return new OpentofuModules(run, roots, tested);
    }

    @Test
    void validatesARootModuleAndOnlyTestsTheModuleItCalls() {
        OpentofuModules modules = this.modules(
            Map.of("validate", Map.entry(0, VALID), "test", Map.entry(0, PASSED)), List.of(LIVE, ROOT),
            List.of(LIVE, SIZE)
        );
        assertAll(
            () -> assertEquals(List.of(), modules.findings()),
            () -> assertEquals(
                List.of(
                    "init", "validate", "show", "init infra/live", "validate infra/live", "show infra/live",
                    "test infra/live",
                    "init infra/size", "test infra/size"
                ),
                this.commands
            ),
            () -> assertTrue(Files.exists(this.directory.resolve("root-validate.json"))),
            () -> assertTrue(Files.exists(this.directory.resolve("infra-size-test.json"))),
            () -> assertEquals(
                Map.of(
                    ROOT, this.directory.resolve("root-show.json"), LIVE, this.directory.resolve("infra-live-show.json")
                ),
                modules.configurations()
            )
        );
    }

    @Test
    void leavesOutTheTestsOfAModuleThatIsNotValid() {
        OpentofuModules modules = this.modules(
            Map.of("validate", Map.entry(1, INVALID)), List.of(LIVE), List.of(LIVE)
        );
        assertAll(
            () -> assertEquals(List.of("infra/live: error: Unknown variable"), modules.findings()),
            () -> assertEquals(List.of("init infra/live", "validate infra/live"), this.commands),
            () -> assertEquals(Map.of(), modules.configurations())
        );
    }

    @Test
    void stopsAtAModuleThatDoesNotInitialize() {
        OpentofuModules modules = this.modules(
            Map.of("init", Map.entry(1, "Error: Provider dependency changes detected\n")), List.of(LIVE), List.of(LIVE)
        );
        assertAll(
            () -> assertEquals(List.of("infra/live: Provider dependency changes detected"), modules.findings()),
            () -> assertEquals(List.of("init infra/live"), this.commands)
        );
    }

    @Test
    void failsWhenInitializationFailsWithoutSayingWhy() {
        OpentofuModules modules = this.modules(Map.of("init", Map.entry(125, "")), List.of(LIVE), List.of());
        assertThrows(IOException.class, modules::findings);
    }

    @Test
    void failsWhenTheConfigurationCannotBeShown() {
        OpentofuModules modules = this.modules(
            Map.of("validate", Map.entry(0, VALID), "show", Map.entry(1, "")), List.of(LIVE), List.of()
        );
        assertThrows(IOException.class, modules::findings);
    }
}
