package eu.ciechanowiec.airness.errorprone.text;

import com.google.errorprone.BugPattern;
import com.google.errorprone.VisitorState;
import com.google.errorprone.bugpatterns.BugChecker;
import com.google.errorprone.bugpatterns.BugChecker.BinaryTreeMatcher;
import com.google.errorprone.matchers.Description;
import com.google.errorprone.matchers.Matcher;
import com.google.errorprone.matchers.method.MethodMatchers;
import com.google.errorprone.util.ASTHelpers;
import com.sun.source.tree.BinaryTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.Tree;
import java.io.Serial;
import java.util.Map;

/**
 * Asks a text whether it is empty instead of comparing its length with a number.
 *
 * <p>Every {@link CharSequence}, {@link String} and {@link StringBuilder} included, answers {@code isEmpty()},
 * which states the question a comparison of {@code length()} with zero or one only encodes, and leaves no
 * operator or bound to get wrong. The comparisons reported are those that hold exactly when the text is empty or
 * exactly when it is not, written with the length on either side.
 */
@BugPattern(
    summary = "Ask isEmpty() whether the text is empty rather than comparing its length with a number",
    severity = BugPattern.SeverityLevel.ERROR
)
public final class AirnessTextEmptinessUsesIsEmpty extends BugChecker implements BinaryTreeMatcher {

    @Serial
    private static final long serialVersionUID = 1L;

    private static final Matcher<ExpressionTree> LENGTH = MethodMatchers.instanceMethod()
        .onDescendantOf("java.lang.CharSequence")
        .named("length")
        .withNoParameters();

    /**
     * The bound each comparison, with the length on its left, takes to ask about emptiness.
     */
    private static final Map<Tree.Kind, Long> EMPTINESS = Map.of(
        Tree.Kind.EQUAL_TO, 0L, Tree.Kind.NOT_EQUAL_TO, 0L, Tree.Kind.GREATER_THAN, 0L,
        Tree.Kind.LESS_THAN_EQUAL, 0L, Tree.Kind.LESS_THAN, 1L, Tree.Kind.GREATER_THAN_EQUAL, 1L
    );

    @Override
    public Description matchBinary(BinaryTree comparison, VisitorState state) {
        Tree.Kind kind = comparison.getKind();
        boolean lengthOnTheLeft = LENGTH.matches(ASTHelpers.stripParentheses(comparison.getLeftOperand()), state)
            && asksEmptiness(kind, comparison.getRightOperand());
        boolean lengthOnTheRight = LENGTH.matches(ASTHelpers.stripParentheses(comparison.getRightOperand()), state)
            && asksEmptiness(mirrored(kind), comparison.getLeftOperand());
        boolean emptiness = lengthOnTheLeft || lengthOnTheRight;
        return emptiness ? this.describeMatch(comparison) : Description.NO_MATCH;
    }

    /**
     * The comparison with its operands swapped, so a length on the right reads as one on the left.
     */
    private static Tree.Kind mirrored(Tree.Kind kind) {
        return switch (kind) {
            case GREATER_THAN -> Tree.Kind.LESS_THAN;
            case LESS_THAN -> Tree.Kind.GREATER_THAN;
            case GREATER_THAN_EQUAL -> Tree.Kind.LESS_THAN_EQUAL;
            case LESS_THAN_EQUAL -> Tree.Kind.GREATER_THAN_EQUAL;
            default -> kind;
        };
    }

    private static boolean asksEmptiness(Tree.Kind kind, ExpressionTree bound) {
        return ASTHelpers.constValue(bound) instanceof Number value
            && (value instanceof Integer || value instanceof Long)
            && Long.valueOf(value.longValue()).equals(EMPTINESS.get(kind));
    }
}
