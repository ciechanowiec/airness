package eu.ciechanowiec.airness.governance.checkstyle.form;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.governance.checkstyle.CheckstyleRule;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class JumpCheckstyleTest {

    private static final String TOKENS = "IllegalToken";
    private static final String CONTINUE = "AirnessLoopEndsWithoutContinue";
    private static final String BREAK = "AirnessSwitchRuleEndsWithoutBreak";
    private static final String HEADER = "AirnessLoopConditionIsInItsHeader";
    private static final String ELSE = "AirnessNoElseAfterAnExit";

    @Test
    void refusesTheAssertStatementAndTheLabelInEverySpelling(@TempDir Path directory) {
        List<String> refused = List.of(
            "assert ready;", "assert value > 0 : \"positive\";",
            "outer: for (String name : names) { step(); }", "block: { step(); }"
        );
        assertEquals(
            List.of(), FormCases.unreported(directory, TOKENS, sources(refused)), "each assert and label is reported"
        );
        List<String> clean = List.of("if (!ready) { throw new IllegalStateException(); }");
        assertEquals(List.of(), FormCases.reported(directory, TOKENS, sources(clean)), "a throw is not reported");
    }

    @Test
    void reportsAContinueThatEndsTheBodyOfEveryLoopForm(@TempDir Path directory) {
        List<String> idle = List.of(
            "for (int index = 0; index < value; index++) { step(); continue; }",
            "for (String name : names) { step(); continue; }",
            "while (ready) { step(); continue; }",
            "do { step(); continue; } while (ready);",
            "for (String name : names) { if (done) { step(); continue; } }",
            "for (String name : names) { if (done) { step(); } else { continue; } }"
        );
        assertEquals(
            List.of(), FormCases.unreported(directory, CONTINUE, sources(idle)), "each idle continue is reported"
        );
    }

    @Test
    void leavesAContinueThatSkipsWorkAlone(@TempDir Path directory) {
        List<String> needed = List.of(
            "for (String name : names) { if (done) { continue; } step(); }",
            "for (String name : names) { switch (value) { case 1: continue; default: step(); } }",
            "for (String name : names) { names.forEach(other -> step()); }"
        );
        assertEquals(
            List.of(), FormCases.reported(directory, CONTINUE, sources(needed)), "no needed continue is reported"
        );
    }

    @Test
    void reportsABreakThatEndsAnArrowCase(@TempDir Path directory) {
        List<String> idle = List.of(
            "switch (value) { case 1 -> { step(); break; } default -> step(); }",
            "switch (value) { case 1 -> { if (done) { step(); break; } } default -> step(); }",
            "switch (value) { case 1 -> { step(); } default -> { step(); break; } }"
        );
        assertEquals(List.of(), FormCases.unreported(directory, BREAK, sources(idle)), "each idle break is reported");
    }

    @Test
    void leavesABreakThatLeavesALoopOrAColonCaseAlone(@TempDir Path directory) {
        List<String> needed = List.of(
            "switch (value) { case 1: step(); break; default: step(); }",
            "switch (value) { case 1 -> { while (ready) { step(); break; } } default -> step(); }",
            "switch (value) { case 1 -> { if (done) { break; } step(); } default -> step(); }"
        );
        assertEquals(List.of(), FormCases.reported(directory, BREAK, sources(needed)), "no needed break is reported");
    }

    @Test
    void reportsAnEndlessLoopThatFirstTestsItsWayOut(@TempDir Path directory) {
        List<String> loops = List.of(
            "while (true) { if (done) { break; } step(); }",
            "for (;;) { if (done) { break; } step(); }",
            "do { if (done) { break; } step(); } while (true);",
            "while (true) { if (done) { break; } switch (value) { case 1: step(); break; default: step(); } }"
        );
        assertEquals(
            List.of(), FormCases.unreported(directory, HEADER, sources(loops)), "each endless loop is reported"
        );
    }

    @Test
    void leavesAnEndlessLoopWithAnotherExitOrNothingElseAlone(@TempDir Path directory) {
        List<String> loops = List.of(
            "while (true) { if (done) { break; } }",
            "while (true) { if (done) { break; } step(); if (ready) { break; } }",
            "while (true) { step(); if (done) { break; } }",
            "while (true) { if (done) { break; } else { step(); } step(); }",
            "while (ready) { if (done) { break; } step(); }"
        );
        assertEquals(List.of(), FormCases.reported(directory, HEADER, sources(loops)), "no other loop is reported");
    }

    @Test
    void reportsAnElseAfterEveryKindOfExit(@TempDir Path directory) {
        List<String> branches = List.of(
            "if (ready) { return 1; } else { step(); }",
            "if (ready) { throw new IllegalStateException(); } else { step(); }",
            "for (String name : names) { if (ready) { break; } else { step(); } }",
            "for (String name : names) { if (ready) { continue; } else { step(); } }",
            "int yielded = switch (value) { case 1 -> { if (ready) { yield 1; } else { yield 2; } } default -> 0; };"
        );
        assertEquals(
            List.of(), FormCases.unreported(directory, ELSE, sources(branches)), "each else after an exit is reported"
        );
        String chain = "if (ready) { return 1; } else if (done) { return 2; } else { step(); }";
        assertEquals(2, CheckstyleRule.findings(directory, sources(List.of(chain)).getFirst(), ELSE));
    }

    @Test
    void leavesAnElseAfterABranchThatCarriesOnAlone(@TempDir Path directory) {
        List<String> branches = List.of(
            "if (ready) { step(); } else { step(); }",
            "if (ready) { step(); } else if (done) { return 2; } else { step(); }",
            "if (ready) { return 1; }"
        );
        assertEquals(List.of(), FormCases.reported(directory, ELSE, sources(branches)), "no other else is reported");
    }

    private static List<String> sources(List<String> bodies) {
        return bodies.stream().map(JumpCheckstyleTest::source).toList();
    }

    private static String source(String body) {
        return """
            class Sample {
                private int count;

                int run(boolean ready, boolean done, int value, java.util.List<String> names) {
                    %s
                    return value;
                }

                void step() {
                    this.count++;
                }
            }
            """.formatted(body);
    }
}
