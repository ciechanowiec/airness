package eu.ciechanowiec.airness.errorprone.correctness;

import com.google.errorprone.BugPattern;
import com.google.errorprone.VisitorState;
import com.google.errorprone.bugpatterns.BugChecker;
import com.google.errorprone.bugpatterns.BugChecker.LambdaExpressionTreeMatcher;
import com.google.errorprone.bugpatterns.BugChecker.ReturnTreeMatcher;
import com.google.errorprone.matchers.Description;
import com.google.errorprone.matchers.Matcher;
import com.google.errorprone.matchers.Matchers;
import com.google.errorprone.matchers.method.MethodMatchers;
import com.google.errorprone.util.ASTHelpers;
import com.sun.source.tree.BinaryTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.ParenthesizedTree;
import com.sun.source.tree.ReturnTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.TypeCastTree;
import com.sun.tools.javac.code.Type;
import java.io.Serial;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;
import javax.lang.model.type.TypeKind;
import org.jspecify.annotations.Nullable;

/**
 * Orders two values by comparing them rather than by returning their difference.
 *
 * <p>The difference of two {@code int} or {@code long} values overflows when they lie further apart than half
 * the range of the type, and the overflowed result has the wrong sign, so the ordering breaks for large or
 * negative values while it holds for every small one a test is likely to try. The difference of two
 * floating-point values truncated to an integer reads any gap below one as equality. {@link Integer#compare},
 * {@link Long#compare} and {@link Double#compare} answer the same question without either fault.
 *
 * <p>The check reads what a {@code compareTo} of a {@link Comparable}, a {@code compare} of a
 * {@code Comparator} or a comparator lambda returns, through parentheses, casts and {@link Integer#signum} or
 * {@link Long#signum}. A difference of two {@code byte}, {@code short} or {@code char} values cannot overflow
 * an {@code int}, and neither can a difference of two sizes or lengths, which are never negative, so those
 * pass, and so does a difference the compiler computes from constants.
 */
@BugPattern(
    summary = "Order the values with Integer.compare, Long.compare or Double.compare rather than returning their"
        + " difference, which overflows or truncates",
    severity = BugPattern.SeverityLevel.ERROR
)
public final class AirnessComparisonDoesNotSubtract extends BugChecker
                                                    implements ReturnTreeMatcher, LambdaExpressionTreeMatcher {

    @Serial
    private static final long serialVersionUID = 1L;

    private static final Matcher<ExpressionTree> SIGNUM = MethodMatchers.staticMethod()
        .onClassAny("java.lang.Integer", "java.lang.Long")
        .named("signum");

    private static final Matcher<ExpressionTree> MEASURE = Matchers.anyOf(
        MethodMatchers.instanceMethod().onDescendantOfAny("java.util.Collection", "java.util.Map").named("size")
            .withNoParameters(),
        MethodMatchers.instanceMethod().onDescendantOf("java.lang.CharSequence").named("length")
            .withNoParameters()
    );

    private static final Set<TypeKind> NARROW = Set.of(TypeKind.BYTE, TypeKind.SHORT, TypeKind.CHAR);

    @Override
    public Description matchReturn(ReturnTree returned, VisitorState state) {
        Tree enclosing = state.findEnclosing(MethodTree.class, LambdaExpressionTree.class);
        boolean ordering = switch (enclosing) {
            case MethodTree method -> Members.comparesTwo(ASTHelpers.getSymbol(method), state)
                || Members.comparesToAnother(ASTHelpers.getSymbol(method), state);
            case LambdaExpressionTree lambda -> Members.isComparator(lambda);
            case null, default -> false;
        };
        return ordering ? this.judge(returned.getExpression(), false, state) : Description.NO_MATCH;
    }

    @Override
    public Description matchLambdaExpression(LambdaExpressionTree lambda, VisitorState state) {
        boolean expression = lambda.getBodyKind() == LambdaExpressionTree.BodyKind.EXPRESSION;
        return expression && Members.isComparator(lambda)
            ? this.judge((ExpressionTree) lambda.getBody(), false, state) : Description.NO_MATCH;
    }

    private Description judge(@Nullable ExpressionTree returned, boolean truncated, VisitorState state) {
        return switch (returned) {
            case ParenthesizedTree parenthesized -> this.judge(parenthesized.getExpression(), truncated, state);
            case TypeCastTree cast -> this.judge(cast.getExpression(), true, state);
            case MethodInvocationTree call when SIGNUM.matches(call, state) ->
                this.judge(call.getArguments().getFirst(), truncated, state);
            case BinaryTree difference -> this.difference(difference, truncated, state);
            case null, default -> Description.NO_MATCH;
        };
    }

    private Description difference(BinaryTree difference, boolean truncated, VisitorState state) {
        return difference.getKind() == Tree.Kind.MINUS && faulty(difference, truncated, state)
            ? this.describeMatch(difference) : Description.NO_MATCH;
    }

    private static boolean faulty(BinaryTree difference, boolean truncated, VisitorState state) {
        TypeKind kind = kind(difference, state);
        if (kind == TypeKind.FLOAT || kind == TypeKind.DOUBLE) {
            return truncated;
        }
        boolean integral = kind == TypeKind.INT || kind == TypeKind.LONG;
        boolean computed = Optional.ofNullable(ASTHelpers.constValue(difference)).isEmpty();
        return integral && computed && mayOverflow(difference, state);
    }

    /**
     * Whether the difference can overflow: neither are both operands narrower than an int nor are both sizes,
     * which are never negative.
     */
    private static boolean mayOverflow(BinaryTree difference, VisitorState state) {
        return !bothOperands(difference, operand -> NARROW.contains(kind(operand, state)))
            && !bothOperands(difference, operand -> measure(operand, state));
    }

    private static boolean bothOperands(BinaryTree difference, Predicate<ExpressionTree> test) {
        return Stream.of(difference.getLeftOperand(), difference.getRightOperand())
            .map(ASTHelpers::stripParentheses)
            .allMatch(test);
    }

    private static boolean measure(ExpressionTree operand, VisitorState state) {
        boolean arrayLength = operand instanceof MemberSelectTree select
            && select.getIdentifier().contentEquals("length")
            && Optional.ofNullable(ASTHelpers.getType(select.getExpression())).filter(
                type -> type.getKind()
                    == TypeKind.ARRAY
            ).isPresent();
        return arrayLength || MEASURE.matches(operand, state);
    }

    private static TypeKind kind(Tree tree, VisitorState state) {
        return Optional.ofNullable(ASTHelpers.getType(tree))
            .map(type -> state.getTypes().unboxedTypeOrType(type))
            .map(Type::getKind)
            .orElse(TypeKind.NONE);
    }
}
