package eu.ciechanowiec.airness.errorprone.correctness;

import com.google.errorprone.BugPattern;
import com.google.errorprone.VisitorState;
import com.google.errorprone.bugpatterns.BugChecker;
import com.google.errorprone.bugpatterns.BugChecker.MethodInvocationTreeMatcher;
import com.google.errorprone.matchers.Description;
import com.google.errorprone.matchers.Matcher;
import com.google.errorprone.matchers.Matchers;
import com.google.errorprone.matchers.method.MethodMatchers;
import com.google.errorprone.suppliers.Supplier;
import com.google.errorprone.suppliers.Suppliers;
import com.google.errorprone.util.ASTHelpers;
import com.sun.source.tree.BinaryTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.Tree;
import com.sun.tools.javac.code.Type;
import java.io.Serial;
import java.util.List;
import java.util.Optional;

/**
 * Keeps data out of a format string.
 *
 * <p>A format method reads every percent sign of its format string, or every brace and apostrophe of a
 * {@code MessageFormat} pattern, as syntax. Text concatenated into the format string is read the same way, so
 * a name, a path or a message that happens to hold one of those characters throws, drops text or swallows an
 * argument meant for a later placeholder. Passing the text as an argument of a placeholder prints it as it is.
 *
 * <p>The check reads the format string of {@link String#format}, the receiver of {@link String#formatted},
 * the {@code printf} and {@code format} of {@code PrintStream}, {@code PrintWriter}, {@code Formatter} and
 * {@code Console}, and the pattern of {@code MessageFormat.format}, after an optional {@code Locale}. A
 * concatenation the compiler computes from constants holds no data and passes.
 */
@BugPattern(
    summary = "Pass the varying text as an argument of a placeholder rather than concatenating it into the format"
        + " string, where its percent signs or braces are read as syntax",
    severity = BugPattern.SeverityLevel.ERROR
)
public final class AirnessFormatStringIsNotConcatenated extends BugChecker implements MethodInvocationTreeMatcher {

    @Serial
    private static final long serialVersionUID = 1L;

    private static final Matcher<ExpressionTree> ARGUMENT = Matchers.anyOf(
        MethodMatchers.staticMethod().onClass("java.lang.String").named("format"),
        MethodMatchers.staticMethod().onClass("java.text.MessageFormat").named("format"),
        MethodMatchers.instanceMethod()
            .onDescendantOfAny("java.io.PrintStream", "java.io.PrintWriter", "java.util.Formatter", "java.io.Console")
            .namedAnyOf("format", "printf")
    );

    private static final Supplier<Type> LOCALE = Suppliers.typeFromString("java.util.Locale");

    private static final Matcher<ExpressionTree> RECEIVER = MethodMatchers.instanceMethod()
        .onExactClass("java.lang.String")
        .named("formatted");

    @Override
    public Description matchMethodInvocation(MethodInvocationTree call, VisitorState state) {
        Optional<ExpressionTree> format = Optional.empty();
        if (ARGUMENT.matches(call, state)) {
            format = format(call.getArguments(), state);
        } else if (RECEIVER.matches(call, state)) {
            format = Optional.ofNullable(ASTHelpers.getReceiver(call));
        }
        return format.map(ASTHelpers::stripParentheses)
            .filter(BinaryTree.class::isInstance)
            .filter(concatenation -> concatenation.getKind() == Tree.Kind.PLUS)
            .filter(concatenation -> Optional.ofNullable(ASTHelpers.constValue(concatenation)).isEmpty())
            .map(this::describeMatch)
            .orElse(Description.NO_MATCH);
    }

    private static Optional<ExpressionTree> format(List<? extends ExpressionTree> arguments, VisitorState state) {
        boolean localized = !arguments.isEmpty()
            && ASTHelpers.isSameType(ASTHelpers.getType(arguments.getFirst()), LOCALE.get(state), state);
        return arguments.stream()
            .skip(localized ? 1 : 0)
            .findFirst()
            .filter(format -> ASTHelpers.isSameType(ASTHelpers.getType(format), state.getSymtab().stringType, state))
            .map(ExpressionTree.class::cast);
    }
}
