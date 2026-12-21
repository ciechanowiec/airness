package eu.ciechanowiec.airness.errorprone.correctness;

import com.google.errorprone.BugPattern;
import com.google.errorprone.VisitorState;
import com.google.errorprone.bugpatterns.BugChecker;
import com.google.errorprone.bugpatterns.BugChecker.MethodInvocationTreeMatcher;
import com.google.errorprone.bugpatterns.BugChecker.SwitchExpressionTreeMatcher;
import com.google.errorprone.bugpatterns.BugChecker.SwitchTreeMatcher;
import com.google.errorprone.matchers.Description;
import com.google.errorprone.matchers.Matcher;
import com.google.errorprone.matchers.method.MethodMatchers;
import com.google.errorprone.util.ASTHelpers;
import com.sun.source.tree.CaseTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.SwitchExpressionTree;
import com.sun.source.tree.SwitchTree;
import java.io.Serial;
import java.util.List;
import java.util.Optional;
import java.util.function.IntUnaryOperator;
import org.jspecify.annotations.Nullable;

/**
 * Compares text converted to one case only with text that conversion can produce.
 *
 * <p>Text passed through {@code toUpperCase} holds no letter that has an upper-case form, and text passed
 * through {@code toLowerCase} holds no letter that has a lower-case form. Comparing either with a constant
 * that holds such a letter can never match, so the branch it guards is dead and the comparison reads as a
 * test it is not. Usually the constant was written in the wrong case, or the conversion is the wrong one.
 *
 * <p>The check reads {@code equals}, {@code contentEquals}, {@code startsWith}, {@code endsWith} and
 * {@code contains} on a {@link String}, either way round, {@code Objects.equals} and the constant labels of a
 * {@code switch} over the converted text. It follows the conversion through {@code trim}, {@code strip},
 * {@code stripLeading}, {@code stripTrailing}, {@code substring} and {@code repeat}, which keep the case.
 */
@BugPattern(
    summary = "Text converted to one case cannot match a constant that holds letters of the other case",
    severity = BugPattern.SeverityLevel.ERROR
)
public final class AirnessCaseConversionCanMatch extends BugChecker
                                                 implements MethodInvocationTreeMatcher, SwitchTreeMatcher,
                                                 SwitchExpressionTreeMatcher {

    @Serial
    private static final long serialVersionUID = 1L;

    private static final Matcher<ExpressionTree> COMPARISON = MethodMatchers.instanceMethod()
        .onExactClass("java.lang.String")
        .namedAnyOf("equals", "contentEquals", "startsWith", "endsWith", "contains");

    private static final Matcher<ExpressionTree> EQUALS = MethodMatchers.staticMethod()
        .onClass("java.util.Objects")
        .named("equals");

    private static final Matcher<ExpressionTree> PRESERVING = MethodMatchers.instanceMethod()
        .onExactClass("java.lang.String")
        .namedAnyOf("trim", "strip", "stripLeading", "stripTrailing", "substring", "repeat");

    private static final Matcher<ExpressionTree> UPPER = MethodMatchers.instanceMethod()
        .onExactClass("java.lang.String")
        .named("toUpperCase");

    private static final Matcher<ExpressionTree> LOWER = MethodMatchers.instanceMethod()
        .onExactClass("java.lang.String")
        .named("toLowerCase");

    @Override
    public Description matchMethodInvocation(MethodInvocationTree call, VisitorState state) {
        List<? extends ExpressionTree> arguments = call.getArguments();
        Optional<List<ExpressionTree>> sides = Optional.empty();
        if (COMPARISON.matches(call, state) && arguments.size() == 1) {
            sides = Optional.ofNullable(ASTHelpers.getReceiver(call))
                .map(receiver -> List.of(receiver, arguments.getFirst()));
        } else if (EQUALS.matches(call, state)) {
            sides = Optional.of(List.copyOf(arguments));
        }
        return sides.filter(pair -> eitherWay(pair, state))
            .map(_ -> this.describeMatch(call))
            .orElse(Description.NO_MATCH);
    }

    @Override
    public Description matchSwitch(SwitchTree switchTree, VisitorState state) {
        this.labels(switchTree.getExpression(), switchTree.getCases(), state);
        return Description.NO_MATCH;
    }

    @Override
    public Description matchSwitchExpression(SwitchExpressionTree switchTree, VisitorState state) {
        this.labels(switchTree.getExpression(), switchTree.getCases(), state);
        return Description.NO_MATCH;
    }

    private void labels(ExpressionTree selector, List<? extends CaseTree> cases, VisitorState state) {
        cases.stream()
            .flatMap(branch -> branch.getExpressions().stream())
            .filter(label -> mismatched(selector, label, state))
            .forEach(label -> state.reportMatch(this.describeMatch(label)));
    }

    private static boolean eitherWay(List<ExpressionTree> pair, VisitorState state) {
        return mismatched(pair.getFirst(), pair.getLast(), state) || mismatched(pair.getLast(), pair.getFirst(), state);
    }

    private static boolean mismatched(ExpressionTree converted, ExpressionTree constant, VisitorState state) {
        return Optional.ofNullable(ASTHelpers.constValue(constant, String.class))
            .flatMap(text -> conversion(converted, state).filter(convert -> changes(convert, text)))
            .isPresent();
    }

    private static boolean changes(IntUnaryOperator convert, String text) {
        return text.codePoints().anyMatch(point -> convert.applyAsInt(point) != point);
    }

    private static Optional<IntUnaryOperator> conversion(@Nullable ExpressionTree text, VisitorState state) {
        return Optional.ofNullable(text)
            .map(ASTHelpers::stripParentheses)
            .filter(MethodInvocationTree.class::isInstance)
            .map(MethodInvocationTree.class::cast)
            .flatMap(call -> converted(call, state));
    }

    private static Optional<IntUnaryOperator> converted(MethodInvocationTree call, VisitorState state) {
        Optional<IntUnaryOperator> conversion = Optional.empty();
        if (UPPER.matches(call, state)) {
            conversion = Optional.of(Character::toUpperCase);
        } else if (LOWER.matches(call, state)) {
            conversion = Optional.of(Character::toLowerCase);
        } else if (PRESERVING.matches(call, state)) {
            conversion = conversion(ASTHelpers.getReceiver(call), state);
        }
        return conversion;
    }
}
