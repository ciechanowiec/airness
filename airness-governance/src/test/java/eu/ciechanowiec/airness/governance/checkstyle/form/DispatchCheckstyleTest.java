package eu.ciechanowiec.airness.governance.checkstyle.form;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DispatchCheckstyleTest {

    private static final String LOCAL = "AirnessSwitchLocalStaysInItsCase";
    private static final String BLOCK = "AirnessSwitchRuleIsNotABlock";
    private static final String TYPES = "AirnessTypeDispatchIsASwitch";

    @Test
    void reportsALocalOfOneCaseUsedInALaterOne(@TempDir Path directory) {
        List<String> switches = List.of(
            "switch (kind) { case 1: String label = \"one\"; step(); break; default: step(label); }",
            "switch (kind) { case 1: String label = \"one\"; break; case 2: label = \"two\"; break; default: }",
            "switch (kind) { case 1: int count = 1; break; default: kind = count + 1; }"
        );
        assertEquals(
            List.of(), FormCases.unreported(directory, LOCAL, sources(switches)), "each shared local is reported"
        );
    }

    @Test
    void leavesALocalOfItsOwnCaseAlone(@TempDir Path directory) {
        List<String> switches = List.of(
            "switch (kind) { case 1: String label = \"one\"; step(label); break; default: step(); }",
            "switch (kind) { case 1: String label = \"one\"; break; default: step(other.label); }",
            "switch (kind) { case 1: String label = \"one\"; break; default: step(label()); }",
            "switch (kind) { case 1 -> { String label = \"one\"; step(label); } default -> step(); }"
        );
        assertEquals(
            List.of(), FormCases.reported(directory, LOCAL, sources(switches)), "no case-owned local is reported"
        );
    }

    @Test
    void reportsAnArrowCaseWhoseBlockHoldsOneStatement(@TempDir Path directory) {
        List<String> switches = List.of(
            "switch (kind) { case 1 -> { step(); } default -> step(); }",
            "switch (kind) { case 1 -> { throw new IllegalStateException(); } default -> step(); }",
            "kind = switch (kind) { case 1 -> { yield 2; } default -> 3; };",
            "switch (kind) { case 1 -> {\n// Steps once.\nstep();\n} default -> step(); }"
        );
        assertEquals(
            List.of(), FormCases.unreported(directory, BLOCK, sources(switches)),
            "each single-statement block is reported"
        );
    }

    @Test
    void leavesABlockThatNeedsItsBracesAlone(@TempDir Path directory) {
        List<String> switches = List.of(
            "switch (kind) { case 1 -> { step(); step(); } default -> step(); }",
            "kind = switch (kind) { case 1 -> { int next = kind + 1; yield next; } default -> 3; };",
            "switch (kind) { case 1 -> step(); default -> { } }",
            "switch (kind) { case 1: { step(); } break; default: step(); }"
        );
        assertEquals(List.of(), FormCases.reported(directory, BLOCK, sources(switches)), "no needed block is reported");
    }

    @Test
    void reportsAChainOfTypeTestsInEitherForm(@TempDir Path directory) {
        List<String> chains = List.of(
            "if (value instanceof String) { step(); } else if (value instanceof Integer) { step(); }",
            "if (value instanceof String text) { step(); } else if (value instanceof Integer number) { step(); }",
            "if (ready && value instanceof String) { step(); } else if (!(value instanceof Integer)) { step(); }",
            "if (value instanceof String) { return 1; }\nif (value instanceof Integer) { return 2; }",
            "if (value instanceof String) { step(); } else if (value instanceof Integer) { step(); } "
                + "else if (value instanceof Long) { step(); }"
        );
        assertEquals(List.of(), FormCases.unreported(directory, TYPES, sources(chains)), "each chain is reported once");
    }

    @Test
    void leavesASingleTestOrAChainOfOtherTestsAlone(@TempDir Path directory) {
        List<String> chains = List.of(
            "if (value instanceof String) { step(); } else { step(); }",
            "if (value instanceof String) { step(); } else if (ready) { step(); }",
            "if (ready) { step(); } else if (value instanceof String) { step(); }",
            "if (value instanceof String) { step(); }\nstep();\nif (value instanceof Integer) { step(); }",
            "if (java.util.Objects.equals(value instanceof String, ready)) { step(); } "
                + "else if (java.util.Objects.equals(value instanceof Integer, ready)) { step(); }"
        );
        assertEquals(List.of(), FormCases.reported(directory, TYPES, sources(chains)), "no other chain is reported");
    }

    private static List<String> sources(List<String> bodies) {
        return bodies.stream().map(DispatchCheckstyleTest::source).toList();
    }

    private static String source(String body) {
        return """
            class Sample {
                private String label;

                int run(Object value, int kind, boolean ready, Sample other) {
                    %s
                    return kind;
                }

                void step() {
                    this.label = "";
                }

                String label() {
                    return this.label;
                }
            }
            """.formatted(body);
    }
}
