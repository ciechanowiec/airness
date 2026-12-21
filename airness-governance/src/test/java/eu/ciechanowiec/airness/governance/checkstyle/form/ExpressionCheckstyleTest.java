package eu.ciechanowiec.airness.governance.checkstyle.form;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ExpressionCheckstyleTest {

    private static final String CONDITION = "AirnessConditionStaysShort";
    private static final String ARITHMETIC = "AirnessArithmeticStaysShort";
    private static final String COMPOUND = "AirnessAssignmentIsCompound";
    private static final String MINUS = "AirnessUnaryMinusIsNotAnOperand";
    private static final String LAMBDA = "AirnessLambdaParameterTypeIsInferred";

    @Test
    void reportsAConditionOfMoreThanThreeTermsThatMixesItsParts(@TempDir Path directory) {
        List<String> conditions = List.of(
            "boolean mixed = (first || second) && (third || fourth);",
            "boolean mixed = first || second && third || fourth;",
            "boolean compared = left > 1 && right > 1 && first && second;",
            "boolean negated = first && !second && third && fourth;",
            "boolean bitwise = (first | second) & (third | fourth);",
            "if ((first || second) && (third || fourth)) { left++; }"
        );
        assertEquals(
            List.of(), FormCases.unreported(directory, CONDITION, sources(conditions)),
            "each long condition is reported"
        );
    }

    @Test
    void leavesAShortConditionAPlainChainAndAWholeBodyAlone(@TempDir Path directory) {
        List<String> conditions = List.of(
            "boolean pure = first && second && third && fourth;",
            "boolean pure = first || flag() || this.flag() || true;",
            "boolean mixed = (first || second) && third;",
            "boolean separate = java.util.Objects.equals(first && second, third && fourth);"
        );
        assertEquals(
            List.of(), FormCases.reported(directory, CONDITION, sources(conditions)), "no other condition is reported"
        );
    }

    @Test
    void reportsArithmeticOfMoreThanSixTerms(@TempDir Path directory) {
        List<String> sums = List.of(
            "int sum = left * right - left * right + left - right + left * 2;",
            "int sum = left - (right - (left - right)) - left - right - left;",
            "int sum = -left * right / left % right - left * right + -right;"
        );
        assertEquals(
            List.of(), FormCases.unreported(directory, ARITHMETIC, sources(sums)), "each long expression is reported"
        );
    }

    @Test
    void leavesShortArithmeticAndConcatenationAlone(@TempDir Path directory) {
        List<String> sums = List.of(
            "int sum = left * right - left * right + left - right;",
            "String text = \"a\" + left + right + (left - right) + left + right + left;",
            "String text = String.valueOf(left) + right + left + right + left + right + left;"
        );
        assertEquals(
            List.of(), FormCases.reported(directory, ARITHMETIC, sources(sums)), "no other expression is reported"
        );
    }

    @Test
    void reportsAnAssignmentThatNamesItsTargetTwice(@TempDir Path directory) {
        List<String> assignments = List.of(
            "left = left + right;", "left = left - right;", "left = left * right;", "left = left / right;",
            "left = left % right;", "left = left << right;", "left = left >> right;", "left = left >>> right;",
            "left = left & right;", "left = left | right;", "left = left ^ right;", "left = (left + right);",
            "this.total = this.total + right;"
        );
        assertEquals(
            List.of(), FormCases.unreported(directory, COMPOUND, sources(assignments)),
            "each repeated target is reported"
        );
    }

    @Test
    void leavesAnAssignmentWithAnotherFirstOperandAlone(@TempDir Path directory) {
        List<String> assignments = List.of(
            "left = right - left;", "left += right;", "left = right + left;", "this.total = right + 1;",
            "int next = left + right;", "first = first && second;"
        );
        assertEquals(
            List.of(), FormCases.reported(directory, COMPOUND, sources(assignments)), "no other assignment is reported"
        );
    }

    @Test
    void reportsANegatedOperandOfAnAdditionOrASubtraction(@TempDir Path directory) {
        List<String> negations = List.of(
            "int sum = left + -right;", "int sum = left - -right;", "int sum = left + (-right);", "left += -right;",
            "left -= -right;"
        );
        assertEquals(
            List.of(), FormCases.unreported(directory, MINUS, sources(negations)), "each negated operand is reported"
        );
    }

    @Test
    void leavesALeadingMinusAndAConcatenationAlone(@TempDir Path directory) {
        List<String> negations = List.of(
            "int sum = -left + right;", "int sum = left * -right;", "String text = \"total \" + -right;",
            "left = -right;"
        );
        assertEquals(List.of(), FormCases.reported(directory, MINUS, sources(negations)), "no other minus is reported");
    }

    @Test
    void reportsALambdaThatRestatesItsParameterTypes(@TempDir Path directory) {
        List<String> lambdas = List.of(
            "java.util.function.IntUnaryOperator step = (int value) -> value + 1;",
            "java.util.function.BinaryOperator<String> join = (String one, String two) -> one + two;",
            "java.util.function.Function<String, Integer> size = (String text) -> { return text.length(); };",
            "java.util.List.of(\"a\").forEach((String text) -> text.strip());"
        );
        assertEquals(
            List.of(), FormCases.unreported(directory, LAMBDA, sources(lambdas)), "each restated type is reported"
        );
    }

    @Test
    void leavesAnInferredAnAnnotatedAndAChainedLambdaAlone(@TempDir Path directory) {
        List<String> lambdas = List.of(
            "java.util.function.IntUnaryOperator step = value -> value + 1;",
            "java.util.function.BinaryOperator<String> join = (one, two) -> one + two;",
            "java.util.function.UnaryOperator<String> same = (@Deprecated String text) -> text;",
            "java.util.Comparator<String> order = java.util.Comparator.comparing((String text) -> text.length())"
                + ".thenComparing(text -> text);"
        );
        assertEquals(List.of(), FormCases.reported(directory, LAMBDA, sources(lambdas)), "no needed type is reported");
    }

    private static List<String> sources(List<String> bodies) {
        return bodies.stream().map(ExpressionCheckstyleTest::source).toList();
    }

    private static String source(String body) {
        return """
            class Sample {
                private int total;

                Object run(boolean first, boolean second, boolean third, boolean fourth, int left, int right) {
                    %s
                    return left;
                }

                boolean whole(boolean first, boolean second, boolean third, boolean fourth) {
                    return (first || second) && (third || fourth);
                }

                boolean flag() {
                    return true;
                }
            }
            """.formatted(body);
    }
}
