package eu.ciechanowiec.airness.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.bytecode.CompiledModule;
import eu.ciechanowiec.airness.governance.bytecode.ProjectStructureCheck;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Airness holds its own classes to the project structure rules it publishes for consumers, over every module the
 * build has compiled by the time this module's tests run.
 *
 * <p>The modules after this one in the build are left out: they compile after these tests, so their output on disk
 * is whatever an earlier build left there.
 */
class SelfProjectStructureTest {

    private static final String SELF = "airness-maven-plugin";

    @Test
    void everyHarnessModuleBuiltBeforeThePluginAnswersToTheStructureRules() {
        List<Path> built = Stream.concat(
            SelfModules.directories().stream().takeWhile(module -> !module.endsWith(SELF)),
            SelfModules.directories().stream().filter(module -> module.endsWith(SELF))
        ).toList();
        List<CompiledModule> modules = built.stream().map(
            module -> new CompiledModule(
                module.resolve("target/classes"), module.resolve("target/test-classes"),
                Stream.of("src/main/java", "src/test/java").map(module::resolve).filter(Files::isDirectory).toList(),
                true
            )
        ).toList();
        List<String> broken = new ProjectStructureCheck(modules).findings().stream()
            .filter(finding -> !finding.clean()).map(Findings::report).toList();
        assertEquals(List.of(), broken, "the harness answers to the structure rules it publishes for consumers");
    }
}
