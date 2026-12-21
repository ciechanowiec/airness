package eu.ciechanowiec.airness.it.analysis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.Harness;
import java.nio.file.Files;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("analysis")
@ResourceLock("analysis")
class AirnessCompilerRulesTest {

    private static final String DRAW_SOURCE = "src/main/java/org/sample/Draw.java";

    @Test
    void anAirnessCompilerRuleFailsTheCompile() {
        assertEquals(1, Run.ENFORCEMENT.status(), Run.ENFORCEMENT::toString);
    }

    @Test
    void theFindingNamesTheAirnessRuleAtItsFile() {
        assertTrue(Run.ENFORCEMENT.matches("Draw[.]java:.*AirnessJdkApiHasAModernForm"), Run.ENFORCEMENT::toString);
    }

    @Test
    void anAirnessCompilerFindingDoesNotStopTheCompile() {
        assertEquals(0, Run.REPORT_ONLY.status(), Run.REPORT_ONLY::toString);
    }

    @Test
    void theAirnessCompilerFindingStaysVisible() {
        assertTrue(Run.REPORT_ONLY.matches("Draw[.]java:.*AirnessJdkApiHasAModernForm"), Run.REPORT_ONLY::toString);
    }

    @Test
    void anExecutionModelCheckRefusesAJustifiedSuppression() {
        assertEquals(1, Run.SUPPRESSED.status(), Run.SUPPRESSED::toString);
    }

    @Test
    void thePlatformPoolIsStillReported() {
        assertTrue(Run.SUPPRESSED.matches("Pool[.]java:.*AirnessThreadIsVirtual"), Run.SUPPRESSED::toString);
    }

    /**
     * The builds every test reads, enforcing and report-only, then enforcing again once the source asks for a
     * platform pool behind a justified suppression, run once, when the first test reaches them.
     */
    private static final class Run {

        private static final Consumer CONSUMER = Consumer.copy("modernization-compiler")
            .copyFrom(Harness.fixture("analysis/Draw.java"), DRAW_SOURCE);
        private static final Execution ENFORCEMENT = CONSUMER.maven("modernization_compiler", "compile");
        private static final Execution REPORT_ONLY = CONSUMER.maven(
            "modernization_compiler_report", "compile", "-Dairness.enforce=false"
        );
        // The execution-model checks admit no suppression, so a justified one changes nothing.
        private static final Execution SUPPRESSED = suppressed();

        @SneakyThrows
        private static Execution suppressed() {
            Files.delete(CONSUMER.directory().resolve(DRAW_SOURCE));
            CONSUMER.copyFrom(Harness.fixture("analysis/Pool.java"), "src/main/java/org/sample/Pool.java");
            return CONSUMER.maven("execution_model_suppressed", "compile");
        }
    }
}
