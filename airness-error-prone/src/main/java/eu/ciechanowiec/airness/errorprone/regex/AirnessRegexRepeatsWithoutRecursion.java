package eu.ciechanowiec.airness.errorprone.regex;

import com.google.errorprone.BugPattern;
import com.google.errorprone.VisitorState;
import com.google.errorprone.bugpatterns.BugChecker;
import com.google.errorprone.bugpatterns.BugChecker.MethodInvocationTreeMatcher;
import com.google.errorprone.matchers.Description;
import com.sun.source.tree.MethodInvocationTree;
import java.io.Serial;

/**
 * Repeats an alternation without a stack frame for each repetition.
 *
 * <p>{@link java.util.regex.Pattern} runs a repeated group whose body can match in more than one way, which an
 * alternation always can, by calling itself once per repetition, so that it can return to each. A text of a few
 * thousand characters then ends in a {@link StackOverflowError}, however simple the expression and though nothing
 * backtracks. A test rarely shows it, because compiled code uses smaller frames than the interpreted code of a server
 * that just started. A possessive quantifier gives up the way back and loops instead, and so does an expression whose
 * repetition is bounded low enough.
 *
 * <p>The expressions judged are those {@link AirnessRegexIsMinimal} reads. A group that repeats without bound is
 * reported when its body holds an alternation at any depth, unless its quantifier is possessive or the alternation
 * stands in a lookaround.
 */
@BugPattern(
    summary = "Repeat an alternation without recursion, which a long text overflows",
    severity = BugPattern.SeverityLevel.ERROR
)
public final class AirnessRegexRepeatsWithoutRecursion extends BugChecker implements MethodInvocationTreeMatcher {

    @Serial
    private static final long serialVersionUID = 1L;

    @Override
    public Description matchMethodInvocation(MethodInvocationTree call, VisitorState state) {
        RegexConstant.read(call, state).ifPresent(
            constant -> RegexRecursion.findings(constant.regex(), constant.flags()).forEach(
                message -> state.reportMatch(
                    this.buildDescription(constant.expression()).setMessage(message).build()
                )
            )
        );
        return Description.NO_MATCH;
    }
}
