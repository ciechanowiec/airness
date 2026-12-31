package eu.ciechanowiec.airness.governance.jq;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * Each condition and each listed value is taken out alone, as far as the operators of jq bind it.
 */
class JqRemovalsTest {

    private static final Pattern SPACE = Pattern.compile("\\s+");

    @Test
    void takesOutEachOperandOfALogicalOperator() {
        assertAll(
            () -> assertEquals(
                List.of("def f: .b or .c;", "def f: .a or .c;", "def f: .c;", "def f: .a and .b;"),
                changed("def f: .a and .b or .c;"), "an operator that binds more holds an operand of the other"
            ),
            () -> assertEquals(
                List.of("def f: .b == 1 and .c | not;", "def f: .a and .c | not;", "def f: .a and .b == 1 | not;"),
                changed("def f: .a and .b == 1 and .c | not;")
            ),
            () -> assertEquals(
                List.of("def f: .x = .b;", "def f: .x = .a;"), changed("def f: .x = .a or .b;")
            )
        );
    }

    @Test
    void takesOutEachValueOfAListAndNoFieldOfAnObject() {
        assertAll(
            () -> assertEquals(
                List.of("def f: IN(\"b\", \"c\");", "def f: IN(\"a\", \"c\");", "def f: IN(\"a\", \"b\");"),
                changed("def f: IN(\"a\", \"b\", \"c\");")
            ),
            () -> assertEquals(
                List.of("def f: [2 | . + 1];", "def f: [1 | . + 1];"), changed("def f: [1, 2 | . + 1];")
            ),
            () -> assertEquals(List.of(), changed("def f: {a: 1, $x, \"b\": 2, (.k): 3, @text \"c\": 4};")),
            () -> assertEquals(
                List.of("def f: \"\\(2)\";", "def f: \"\\(1)\";"), changed("def f: \"\\(1, 2)\";"),
                "a string holds programs"
            )
        );
    }

    @Test
    void replacesEachConditionWithFalseAndTheLastOneWithTrueAsWell() {
        assertAll(
            () -> assertEquals(
                List.of("def f: if false then 1 else 2 end;", "def f: if true then 1 else 2 end;"),
                changed("def f: if .a then 1 else 2 end;")
            ),
            () -> assertEquals(
                List.of(
                    "def f: if false then 1 elif .b then 2 end;", "def f: if .a then 1 elif false then 2 end;",
                    "def f: if .a then 1 elif true then 2 end;"
                ),
                changed("def f: if .a then 1 elif .b then 2 end;")
            )
        );
    }

    @Test
    void namesTheLineAndThePartEachChangeTakesOut() {
        String module = "# notes\ndef f:\n  if .a # why\n  then 1 else 2 end\n  | . and " + "x".repeat(70) + ";";
        assertEquals(
            List.of(
                "3 with false in place of `.a`", "3 with true in place of `.a`", "5 without `.`",
                "5 without `" + "x".repeat(60) + "...`"
            ),
            JqRemovals.of(module).stream().map(removal -> removal.line() + " " + removal.what()).toList()
        );
    }

    @Test
    void showsAStringThatHoldsAHashInFull() {
        assertEquals(
            List.of("without `\"#one\"`", "without `\"#two\"`"),
            JqRemovals.of("def f: IN(\"#one\", \"#two\");").stream().map(JqRemoval::what).toList()
        );
    }

    @Test
    void takesNoKeyFieldOrTextForAnOperator() {
        assertEquals(
            List.of(), changed("def f: {if, or, and: .and}.if | $or | \"no \\\" and, or\" | .[1:2]; # and, or if\n")
        );
    }

    private static List<String> changed(String module) {
        return JqRemovals.of(module).stream()
            .map(removal -> SPACE.matcher(removal.applied(module)).replaceAll(" "))
            .map(
                text -> text.replace(" ;", ";").replace("( ", "(").replace(" )", ")").replace("[ ", "[")
                    .replace(" ]", "]").replace(" ,", ",")
            ).toList();
    }
}
