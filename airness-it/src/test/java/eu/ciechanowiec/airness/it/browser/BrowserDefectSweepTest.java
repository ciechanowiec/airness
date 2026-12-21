package eu.ciechanowiec.airness.it.browser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.Harness;
import java.nio.file.Files;
import java.util.function.Function;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.parallel.ResourceLock;

// The planted defects of the visual pages, swept on a fixture of their own, so that this sweep and the sweep of the
// repaired pages, the two longest cases of the suite, can run on separate machines. Both modes write the same pages,
// so a fresh fixture holding only the defects sweeps what the repaired fixture holds, each page broken.
@Tag("browser-defects")
@ResourceLock("browser-defects")
class BrowserDefectSweepTest {

    @Test
    void realDefectsFailTheGate() {
        assertEquals(1, Run.DEFECTS.status(), Run.DEFECTS::toString);
    }

    // airness-it/browser-findings.txt is the single source of the findings the sweep must report, one a line.
    @SneakyThrows
    @TestFactory
    Stream<DynamicTest> browserSweepReportsEveryPlantedFinding() {
        Stream<String> findings = Files.readAllLines(Harness.repository().resolve("airness-it/browser-findings.txt"))
            .stream();
        return DynamicTest.stream(
            findings, Function.identity(),
            finding -> assertTrue(BrowserFixtures.reports(Run.DEFECTS, finding), Run.DEFECTS::toString)
        );
    }

    private static final class Run {

        private static final Execution DEFECTS = BrowserFixtures.swept(
            BrowserFixtures.committed(
                BrowserFixtures.generated(
                    BrowserFixtures.prepared("browser-visual-defects"), "create-visual-pages", "defects"
                ),
                "planted browser defects"
            ),
            "browser_defects"
        );
    }
}
