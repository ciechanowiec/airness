package eu.ciechanowiec.airness.errorprone.regex;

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
import java.io.Serial;
import java.util.List;
import java.util.Optional;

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

    private static final String PATTERN = "java.util.regex.Pattern";

    private static final Matcher<ExpressionTree> COMPILE = MethodMatchers.staticMethod()
        .onClass(PATTERN).named("compile");

    private static final Matcher<ExpressionTree> READS_REGEX = Matchers.anyOf(
        COMPILE,
        MethodMatchers.staticMethod().onClass(PATTERN).named("matches"),
        MethodMatchers.instanceMethod().onExactClass("java.lang.String")
            .namedAnyOf("matches", "split", "splitWithDelimiters", "replaceAll", "replaceFirst"),
        MethodMatchers.instanceMethod().onExactClass("java.util.Scanner").named("useDelimiter")
            .withParameters("java.lang.String")
    );

    @Override
    public Description matchMethodInvocation(MethodInvocationTree call, VisitorState state) {
        List<? extends ExpressionTree> arguments = call.getArguments();
        if (arguments.isEmpty() || !READS_REGEX.matches(call, state)) {
            return Description.NO_MATCH;
        }
        ExpressionTree expression = arguments.getFirst();
        Optional<Integer> flags = COMPILE.matches(call, state) && arguments.size() > 1
            ? Optional.ofNullable(ASTHelpers.constValue(arguments.get(1), Integer.class))
            : Optional.of(0);
        Optional.ofNullable(ASTHelpers.constValue(expression, String.class))
            .filter(_ -> flags.isPresent())
            .map(regex -> RegexShape.findings(regex, flags.orElseThrow()))
            .orElse(List.of())
            .forEach(message -> state.reportMatch(this.buildDescription(expression).setMessage(message).build()));
        return Description.NO_MATCH;
    }
}
