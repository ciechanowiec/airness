package eu.ciechanowiec.airness.governance.checkstyle.form;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.governance.checkstyle.CheckstyleRule;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AnonymousClassCheckstyleTest {

    private static final String SIMPLE = "AirnessAnonymousClassStaysSimple";
    private static final String HIDES = "AirnessAnonymousVariableHidesNothing";
    private static final String DECISION = "if (ready) { step(); }";

    @Test
    void reportsAnAnonymousClassOfMoreThanTenDecisionPoints(@TempDir Path directory) {
        List<String> decisions = List.of(
            DECISION, "for (int index = 0; index < 2; index++) { step(); }", "while (ready) { step(); }",
            "do { step(); } while (ready);", "boolean both = ready && ready;", "boolean either = ready || ready;",
            "int chosen = ready ? 1 : 2;", "switch (name) { case \"a\" -> step(); default -> step(); }",
            "try { step(); } catch (IllegalStateException _) { step(); }", DECISION
        );
        assertEquals(1, findings(directory, SIMPLE, String.join("\n", decisions)), "eleven points are reported");
        assertEquals(
            0, findings(directory, SIMPLE, String.join("\n", decisions.subList(1, decisions.size()))),
            "ten points are not"
        );
    }

    @Test
    void measuresANestedAnonymousClassApartFromItsHolder(@TempDir Path directory) {
        String nested = "Runnable inner = new Runnable() { @Override public void run() { %s } };"
            .formatted(String.join("\n", Collections.nCopies(12, DECISION)));
        assertEquals(1, findings(directory, SIMPLE, nested + "\ninner.run();"), "the inner class alone is reported");
    }

    @Test
    void reportsAVariableThatHidesAParameterOrAnEarlierLocal(@TempDir Path directory) {
        List<String> hiding = List.of(
            "String name = \"inner\";", "String label = \"inner\";",
            "java.util.List.of(\"a\").forEach(name -> step());",
            "java.util.List.of(\"a\").forEach((String label) -> step());",
            "if (this instanceof Runnable name) { step(); }"
        );
        assertEquals(
            List.of(), hiding.stream().filter(body -> findings(directory, HIDES, body) != 1).toList(),
            "each hiding variable is reported"
        );
    }

    @Test
    void leavesAVariableNamedLikeALaterLocalOrNothingAlone(@TempDir Path directory) {
        List<String> distinct = List.of("String later = \"inner\";", "String other = \"inner\";", "step();");
        assertEquals(
            List.of(), distinct.stream().filter(body -> findings(directory, HIDES, body) != 0).toList(),
            "no distinct variable is reported"
        );
    }

    private static int findings(Path directory, String rule, String body) {
        String source = """
            final class Sample {
                void run(String name, boolean ready) {
                    String label = name;
                    Runnable task = new Runnable() {
                        @Override
                        public void run() {
                            %s
                        }
                    };
                    task.run();
                    String later = label;
                }

                void step() {
                    this.hashCode();
                }
            }
            """.formatted(body);
        return CheckstyleRule.findings(directory, source, rule);
    }
}
