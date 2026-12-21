package eu.ciechanowiec.airness.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.bytecode.UnusedClassCheck;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Airness leaves no production class unreached before it fails one in a consumer.
 *
 * <p>Every module of the harness is a library others use, so its public classes are its declared interface, and the
 * check judges every other class by what reaches it from them and from the entry points a framework starts.
 */
class SelfUnusedClassesTest {

    @Test
    void everyHarnessModuleReachesEachOfItsProductionClasses() {
        List<String> unreached = SelfModules.withProductionJava().stream()
            .map(SelfUnusedClassesTest::findings)
            .filter(finding -> !finding.clean())
            .map(Findings::report)
            .toList();
        assertEquals(List.of(), unreached, "the harness answers to the unused-class rule it publishes for consumers");
    }

    private static Findings findings(Path module) {
        return new UnusedClassCheck(module.resolve("target/classes"), List.of(module.resolve("src/main/java")), false)
            .findings();
    }
}
