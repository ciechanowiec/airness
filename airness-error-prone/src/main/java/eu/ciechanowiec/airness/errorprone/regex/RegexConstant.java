package eu.ciechanowiec.airness.errorprone.regex;

import com.google.errorprone.VisitorState;
import com.google.errorprone.matchers.Matcher;
import com.google.errorprone.matchers.Matchers;
import com.google.errorprone.matchers.method.MethodMatchers;
import com.google.errorprone.util.ASTHelpers;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.MethodInvocationTree;
import java.util.List;
import java.util.Optional;

/**
 * A regular expression a call reads, when the compiler knows its value and the flags it is compiled with.
 *
 * @param expression the argument that states the expression
 * @param regex      the expression
 * @param flags      the flags it is compiled with
 */
record RegexConstant(ExpressionTree expression, String regex, int flags) {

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

    /**
     * The constant expression a call reads.
     *
     * @param call  the call
     * @param state the state of the compilation
     * @return the expression, empty for a call that reads none or one whose value or flags are not constant
     */
    static Optional<RegexConstant> read(MethodInvocationTree call, VisitorState state) {
        List<? extends ExpressionTree> arguments = call.getArguments();
        if (arguments.isEmpty() || !READS_REGEX.matches(call, state)) {
            return Optional.empty();
        }
        ExpressionTree expression = arguments.getFirst();
        Optional<Integer> flags = COMPILE.matches(call, state) && arguments.size() > 1
            ? Optional.ofNullable(ASTHelpers.constValue(arguments.get(1), Integer.class))
            : Optional.of(0);
        return Optional.ofNullable(ASTHelpers.constValue(expression, String.class)).flatMap(
            regex -> flags.map(compiled -> new RegexConstant(expression, regex, compiled))
        );
    }
}
