package eu.ciechanowiec.airness.governance.self;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.SelfModules;
import eu.ciechanowiec.airness.governance.java.PackageSizeCheck;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Airness holds its own packages to the size rule it ships, one module at a time as the goal reads them.
 *
 * <p>{@link SelfProseTest} explains why a goal of {@code airness-maven-plugin} cannot reach this repository
 * and why calling the check directly is what closes that.
 */
class SelfPackageSizeTest {

    @Test
    void keepsEachOfItsPackagesToOneArea() {
        Path repository = SelfModules.repository();
        List<Path> modules = SelfModules.withProductionJava();
        assertTrue(modules.size() > 1, "reading one module would not be reading this repository");
        List<PackageSizeCheck> checks = modules.stream()
            .map(module -> new PackageSizeCheck(repository, SelfModules.sourceRoots(module)))
            .toList();
        assertTrue(checks.stream().allMatch(check -> check.scanned() > 0), "every module with Java was read");
        assertEquals(
            List.of(),
            checks.stream().flatMap(check -> check.findings().stream()).filter(verdict -> !verdict.clean())
                .map(Findings::report).toList(),
            "a package above the limit is split into packages for the areas within it, never declared acceptable"
        );
    }
}
