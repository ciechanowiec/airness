package eu.ciechanowiec.airness.errorprone.inference;

import com.google.errorprone.BugPattern;
import com.google.errorprone.VisitorState;
import com.google.errorprone.bugpatterns.BugChecker;
import com.google.errorprone.bugpatterns.BugChecker.MethodInvocationTreeMatcher;
import com.google.errorprone.matchers.Description;
import com.google.errorprone.util.ASTHelpers;
import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.ReturnTree;
import com.sun.source.tree.VariableTree;
import java.io.Serial;

/**
 * Leaves the type arguments of a generic method call to inference where inference arrives at them anyway.
 *
 * <p>A call that initializes a variable of a declared type, is assigned, or is returned receives its type from
 * that target, so written type arguments repeat it. Anywhere else, as a receiver, an argument, an operand or
 * the body of a lambda, and as the initializer of a {@code var}, written type arguments may pick a type or an
 * overload, so they are reported only when the compiler, attributing the enclosing method again without them,
 * infers the same signature for the call and selects the same method for the call it is an argument of.
 * Explicit type arguments of a constructor, where a diamond would do, are the source analyzer's concern.
 */
@BugPattern(
    summary = "The target type supplies these type arguments; remove them",
    severity = BugPattern.SeverityLevel.ERROR
)
public final class AirnessTypeArgumentsAreInferred extends BugChecker implements MethodInvocationTreeMatcher {

    @Serial
    private static final long serialVersionUID = 1L;

    private static final String INFERRED = "The compiler infers these type arguments without them, so remove them";

    @Override
    public Description matchMethodInvocation(MethodInvocationTree invocation, VisitorState state) {
        boolean written = !invocation.getTypeArguments().isEmpty();
        Description description = Description.NO_MATCH;
        if (written && targeted(invocation, state)) {
            description = this.describeMatch(invocation);
        } else if (written && WitnessFreeInference.inferredAlike(invocation, state)) {
            description = this.buildDescription(invocation).setMessage(INFERRED).build();
        }
        return description;
    }

    private static boolean targeted(MethodInvocationTree invocation, VisitorState state) {
        return switch (state.getPath().getParentPath().getLeaf()) {
            case ReturnTree _ -> true;
            case VariableTree variable -> invocation.equals(variable.getInitializer())
                && !ASTHelpers.hasImplicitType(variable, state);
            case AssignmentTree assignment -> invocation.equals(assignment.getExpression());
            case null, default -> false;
        };
    }
}
