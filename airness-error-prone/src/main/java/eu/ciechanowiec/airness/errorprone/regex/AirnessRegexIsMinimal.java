package eu.ciechanowiec.airness.errorprone.regex;

import com.google.errorprone.BugPattern;
import com.google.errorprone.VisitorState;
import com.google.errorprone.bugpatterns.BugChecker;
import com.google.errorprone.bugpatterns.BugChecker.MethodInvocationTreeMatcher;
import com.google.errorprone.matchers.Description;
import com.sun.source.tree.MethodInvocationTree;
import java.io.Serial;

/**
 * Writes a constant regular expression in its plainest spelling.
 *
 * <p>An expression read by {@code Pattern.compile}, {@code Pattern.matches}, {@link String#matches(String)},
 * {@code split}, {@code splitWithDelimiters}, {@code replaceAll}, {@code replaceFirst} or
 * {@code Scanner.useDelimiter} is judged when the compiler knows its value. A backslash before a character
 * that needs none where it stands, a character class listing a member twice or holding one letter, digit or
 * predefined class, an alternation of single characters, an empty branch inside an alternation, and a
 * non-capturing group that neither repeats a sequence nor bounds an alternation each make the reader work out
 * that nothing is meant by them. An expression compiled with {@code COMMENTS} or {@code LITERAL}, or with flags
 * the compiler does not know, is left alone.
 */
@BugPattern(
    summary = "Write the regular expression in its plainest spelling",
    severity = BugPattern.SeverityLevel.ERROR
)
public final class AirnessRegexIsMinimal extends BugChecker implements MethodInvocationTreeMatcher {

    @Serial
    private static final long serialVersionUID = 1L;

    @Override
    public Description matchMethodInvocation(MethodInvocationTree call, VisitorState state) {
        RegexConstant.read(call, state).ifPresent(
            constant -> RegexShape.findings(constant.regex(), constant.flags()).forEach(
                message -> state.reportMatch(
                    this.buildDescription(constant.expression()).setMessage(message).build()
                )
            )
        );
        return Description.NO_MATCH;
    }
}
