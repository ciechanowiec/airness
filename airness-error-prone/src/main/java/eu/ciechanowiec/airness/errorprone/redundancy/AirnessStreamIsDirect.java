package eu.ciechanowiec.airness.errorprone.redundancy;

import com.google.errorprone.BugPattern;
import com.google.errorprone.VisitorState;
import com.google.errorprone.bugpatterns.BugChecker;
import com.google.errorprone.bugpatterns.BugChecker.MethodInvocationTreeMatcher;
import com.google.errorprone.matchers.Description;
import com.google.errorprone.matchers.Matcher;
import com.google.errorprone.matchers.Matchers;
import com.google.errorprone.matchers.method.MethodMatchers;
import com.google.errorprone.util.ASTHelpers;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.tools.javac.tree.JCTree;
import java.io.Serial;
import java.util.Optional;

/**
 * Streams elements or an array directly rather than through a list built only to be streamed.
 *
 * <p>{@code List.of(a, b).stream()} and {@code Arrays.asList(a, b).stream()} build and copy a list that
 * nothing but the stream reads, where {@code Stream.of(a, b)} says the same. An array handed whole to
 * either of them is streamed by {@code Arrays.stream(array)}, and no elements at all by
 * {@code Stream.empty()}. Only a stream taken straight from such a list is reported.
 */
@BugPattern(
    summary = "Stream the elements directly rather than through a list built only to be streamed",
    severity = BugPattern.SeverityLevel.ERROR
)
public final class AirnessStreamIsDirect extends BugChecker implements MethodInvocationTreeMatcher {

    @Serial
    private static final long serialVersionUID = 1L;

    private static final Matcher<ExpressionTree> STREAM = MethodMatchers.instanceMethod()
        .onDescendantOf("java.util.Collection").named("stream").withNoParameters();

    private static final Matcher<ExpressionTree> LISTED = Matchers.anyOf(
        MethodMatchers.staticMethod().onClass("java.util.List").named("of"),
        MethodMatchers.staticMethod().onClass("java.util.Arrays").named("asList")
    );

    @Override
    public Description matchMethodInvocation(MethodInvocationTree call, VisitorState state) {
        return Optional.ofNullable(ASTHelpers.getReceiver(call))
            .filter(_ -> STREAM.matches(call, state))
            .map(ASTHelpers::stripParentheses)
            .filter(MethodInvocationTree.class::isInstance)
            .map(MethodInvocationTree.class::cast)
            .filter(source -> LISTED.matches(source, state))
            .map(source -> this.buildDescription(call).setMessage(message(source)).build())
            .orElse(Description.NO_MATCH);
    }

    private static String message(MethodInvocationTree source) {
        boolean arrayHandedWhole = ASTHelpers.getSymbol(source).isVarArgs()
            && Optional.ofNullable(((JCTree.JCMethodInvocation) source).varargsElement).isEmpty()
            && source.getArguments().size() == 1;
        if (arrayHandedWhole) {
            return "Stream the array with Arrays.stream(array) rather than through a list";
        }
        return source.getArguments().isEmpty()
            ? "Use Stream.empty() rather than streaming an empty list"
            : "Stream the elements with Stream.of(...) rather than through a list";
    }
}
