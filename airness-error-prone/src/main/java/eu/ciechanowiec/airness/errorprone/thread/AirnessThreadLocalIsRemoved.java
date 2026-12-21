package eu.ciechanowiec.airness.errorprone.thread;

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
import com.sun.source.tree.Tree;
import com.sun.source.tree.TypeCastTree;
import java.io.Serial;

/**
 * Clears a {@link ThreadLocal} with {@code remove()} rather than by setting it to null.
 *
 * <p>Setting the value to null keeps the entry in the thread's map, holding null under the thread local, for as
 * long as the thread lives, which for a pooled thread is as long as the application. The kept entry also stops
 * the initial value from coming back: the next {@code get()} answers null instead of what {@code withInitial}
 * or {@code initialValue} supplies. {@code remove()} deletes the entry, so the thread holds nothing and the next
 * read starts from the initial value again.
 */
@BugPattern(
    summary = "Clear a ThreadLocal with remove(), which deletes its entry, rather than with set(null)",
    severity = BugPattern.SeverityLevel.ERROR
)
public final class AirnessThreadLocalIsRemoved extends BugChecker implements MethodInvocationTreeMatcher {

    @Serial
    private static final long serialVersionUID = 1L;

    private static final Matcher<ExpressionTree> SET = MethodMatchers.instanceMethod()
        .onDescendantOf("java.lang.ThreadLocal")
        .named("set");

    @Override
    public Description matchMethodInvocation(MethodInvocationTree invocation, VisitorState state) {
        return SET.matches(invocation, state) && isNull(invocation.getArguments().getFirst())
            ? this.describeMatch(invocation)
            : Description.NO_MATCH;
    }

    private static boolean isNull(ExpressionTree argument) {
        ExpressionTree value = ASTHelpers.stripParentheses(argument);
        return value instanceof TypeCastTree cast
            ? isNull(cast.getExpression())
            : value.getKind() == Tree.Kind.NULL_LITERAL;
    }
}
