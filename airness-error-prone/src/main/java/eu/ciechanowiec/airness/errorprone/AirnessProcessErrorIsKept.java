package eu.ciechanowiec.airness.errorprone;

import com.google.errorprone.BugPattern;
import com.google.errorprone.VisitorState;
import com.google.errorprone.bugpatterns.BugChecker;
import com.google.errorprone.bugpatterns.BugChecker.MethodInvocationTreeMatcher;
import com.google.errorprone.matchers.Description;
import com.google.errorprone.matchers.Matcher;
import com.google.errorprone.matchers.method.MethodMatchers;
import com.google.errorprone.util.ASTHelpers;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.tools.javac.code.Symbol;
import java.io.Serial;
import java.util.function.Predicate;

/**
 * Keeps the error output of a program a {@link ProcessBuilder} starts.
 *
 * <p>A program that fails says why on its error output. Thrown away, it leaves only an exit code, and the caller
 * can only guess at the cause, as by telling a user to run {@code git init} for a repository git refused to read
 * because of its owner. The check reports the error output sent to {@code Redirect.DISCARD}, and the error output
 * merged into a standard output that one call chain sends there. Send it to a file and read its end on a failure,
 * or let the program inherit it.
 */
@BugPattern(
    summary = "Keep a program's error output, which says why the program failed, rather than discard it",
    severity = BugPattern.SeverityLevel.ERROR
)
public final class AirnessProcessErrorIsKept extends BugChecker implements MethodInvocationTreeMatcher {

    @Serial
    private static final long serialVersionUID = 1L;

    private static final String BUILDER = "java.lang.ProcessBuilder";
    private static final String REDIRECT = "java.lang.ProcessBuilder.Redirect";

    private static final Matcher<ExpressionTree> REDIRECT_ERROR = MethodMatchers.instanceMethod()
        .onExactClass(BUILDER)
        .named("redirectError")
        .withParameters(REDIRECT);

    private static final Matcher<ExpressionTree> REDIRECT_OUTPUT = MethodMatchers.instanceMethod()
        .onExactClass(BUILDER)
        .named("redirectOutput")
        .withParameters(REDIRECT);

    private static final Matcher<ExpressionTree> MERGE_ERROR = MethodMatchers.instanceMethod()
        .onExactClass(BUILDER)
        .named("redirectErrorStream")
        .withParameters("boolean");

    @Override
    public Description matchMethodInvocation(MethodInvocationTree invocation, VisitorState state) {
        return discarded(invocation, state) ? this.describeMatch(invocation) : Description.NO_MATCH;
    }

    private static boolean discarded(MethodInvocationTree invocation, VisitorState state) {
        boolean errorDiscarded = discardsTheError(invocation, state);
        boolean mergedThenDiscarded = discardsTheOutput(invocation, state)
            && earlierInChain(invocation, call -> mergesTheError(call, state));
        boolean discardedThenMerged = mergesTheError(invocation, state)
            && earlierInChain(invocation, call -> discardsTheOutput(call, state));
        return errorDiscarded || mergedThenDiscarded || discardedThenMerged;
    }

    private static boolean discardsTheError(MethodInvocationTree call, VisitorState state) {
        return REDIRECT_ERROR.matches(call, state) && discards(call);
    }

    private static boolean discardsTheOutput(MethodInvocationTree call, VisitorState state) {
        return REDIRECT_OUTPUT.matches(call, state) && discards(call);
    }

    private static boolean mergesTheError(MethodInvocationTree call, VisitorState state) {
        return MERGE_ERROR.matches(call, state) && merges(call);
    }

    private static boolean discards(MethodInvocationTree call) {
        Symbol target = ASTHelpers.getSymbol(ASTHelpers.stripParentheses(call.getArguments().getFirst()));
        return target instanceof Symbol.VarSymbol field && field.getSimpleName().contentEquals("DISCARD")
            && field.owner.getQualifiedName().contentEquals(REDIRECT);
    }

    private static boolean merges(MethodInvocationTree call) {
        return Boolean.TRUE.equals(ASTHelpers.constValue(call.getArguments().getFirst(), Boolean.class));
    }

    private static boolean earlierInChain(MethodInvocationTree invocation, Predicate<MethodInvocationTree> wanted) {
        return ASTHelpers.getReceiver(invocation) instanceof MethodInvocationTree call && fromHere(call, wanted);
    }

    private static boolean fromHere(MethodInvocationTree call, Predicate<MethodInvocationTree> wanted) {
        return wanted.test(call) || earlierInChain(call, wanted);
    }
}
