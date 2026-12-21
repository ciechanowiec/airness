package eu.ciechanowiec.airness.errorprone.process;

import com.google.errorprone.BugPattern;
import com.google.errorprone.VisitorState;
import com.google.errorprone.bugpatterns.BugChecker;
import com.google.errorprone.bugpatterns.BugChecker.MethodInvocationTreeMatcher;
import com.google.errorprone.bugpatterns.BugChecker.NewClassTreeMatcher;
import com.google.errorprone.matchers.Description;
import com.google.errorprone.matchers.Matcher;
import com.google.errorprone.matchers.Matchers;
import com.google.errorprone.matchers.method.MethodMatchers;
import com.google.errorprone.util.ASTHelpers;
import com.sun.source.tree.BinaryTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.NewArrayTree;
import com.sun.source.tree.NewClassTree;
import java.io.Serial;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import javax.lang.model.type.TypeKind;

/**
 * Passes a program and its arguments as separate strings instead of one command line built from values.
 *
 * <p>A process is started from a list of arguments, and nothing splits one string into words on the way. A
 * command line built by joining a program with values, such as {@code "git clone " + url} given to a
 * {@link ProcessBuilder}, names a program that does not exist, and where a runtime does split it, a value holding
 * a space or a quote is cut into other arguments. A script handed to a shell with {@code -c} and built from
 * values is parsed by the shell, so a value holding a quote, a semicolon or {@code $(...)} runs as code. The check
 * reports a command given to a {@link ProcessBuilder} or to {@link Runtime#exec(String[])}, written in place,
 * whose only string is built around a space by concatenation, {@link String#format(String, Object...)},
 * {@link String#formatted(Object...)} or {@link String#join(CharSequence, CharSequence...)}, and a shell script
 * built in any of those ways. Pass each value as an argument of its own, and to a shell as a positional parameter,
 * as {@code sh -c 'cp "$1" "$2"' sh from to}. The forms of {@link Runtime#exec(String)} that take one string and
 * split it at spaces are deprecated, and the compiler refuses them already.
 */
@BugPattern(
    summary = "Pass a program and each argument as separate strings rather than one command line built from values",
    severity = BugPattern.SeverityLevel.ERROR
)
public final class AirnessCommandArgumentsAreSeparate extends BugChecker
                                                      implements MethodInvocationTreeMatcher, NewClassTreeMatcher {

    @Serial
    private static final long serialVersionUID = 1L;

    private static final String BUILDER = ProcessBuilder.class.getName();

    private static final Matcher<ExpressionTree> CONSTRUCTOR = MethodMatchers.constructor().forClass(BUILDER);

    private static final Matcher<ExpressionTree> COMMAND = MethodMatchers.instanceMethod()
        .onExactClass(BUILDER)
        .named("command");

    private static final Matcher<ExpressionTree> EXEC = MethodMatchers.instanceMethod()
        .onExactClass("java.lang.Runtime")
        .named("exec");

    private static final Matcher<ExpressionTree> LIST = Matchers.anyOf(
        MethodMatchers.staticMethod().onClass("java.util.List").named("of"),
        MethodMatchers.staticMethod().onClass("java.util.Arrays").named("asList")
    );

    private static final Matcher<ExpressionTree> FORMAT = MethodMatchers.staticMethod()
        .onClass("java.lang.String")
        .namedAnyOf("format", "join");

    private static final Matcher<ExpressionTree> FORMATTED = MethodMatchers.instanceMethod()
        .onExactClass("java.lang.String")
        .named("formatted");

    private static final Set<String> SHELLS = Set.of(
        "sh", "bash", "zsh", "dash", "ksh", "ash", "cmd", "cmd.exe", "powershell", "powershell.exe", "pwsh"
    );

    private static final Pattern SCRIPT_FLAG = Pattern.compile("-[a-z]*c|/[cC]|-[cC]ommand");

    private static final Pattern PATH = Pattern.compile(".*[/\\\\]");

    private static final String COMMAND_LINE
        = "Pass the program and each argument as separate strings rather than one command line built from values";

    private static final String SCRIPT
        = "Pass each value to the shell as a positional parameter rather than building it into the script it parses";

    @Override
    public Description matchNewClass(NewClassTree construction, VisitorState state) {
        return CONSTRUCTOR.matches(construction, state)
            ? this.judge(construction.getArguments(), state)
            : Description.NO_MATCH;
    }

    @Override
    public Description matchMethodInvocation(MethodInvocationTree invocation, VisitorState state) {
        if (COMMAND.matches(invocation, state)) {
            return this.judge(invocation.getArguments(), state);
        }
        boolean takesAnArray = EXEC.matches(invocation, state)
            && ASTHelpers.getSymbol(invocation).getParameters().getFirst().asType().getKind() == TypeKind.ARRAY;
        return takesAnArray
            ? this.judge(invocation.getArguments().subList(0, 1), state)
            : Description.NO_MATCH;
    }

    private Description judge(List<? extends ExpressionTree> arguments, VisitorState state) {
        List<? extends ExpressionTree> command = elements(arguments, state);
        Optional<Description> commandLine = command.size() == 1 && builtAroundASpace(command.getFirst(), state)
            ? Optional.of(this.buildDescription(command.getFirst()).setMessage(COMMAND_LINE).build())
            : Optional.empty();
        return commandLine.or(
            () -> IntStream.range(1, command.size())
                .filter(index -> isScript(command, index, state))
                .mapToObj(index -> this.buildDescription(command.get(index)).setMessage(SCRIPT).build())
                .findFirst()
        ).orElse(Description.NO_MATCH);
    }

    /**
     * The strings of a command written in place: the arguments themselves, or the elements of the one list or
     * array they consist of. A command held in a variable yields none, since what it holds is not read here.
     */
    private static List<? extends ExpressionTree> elements(
        List<? extends ExpressionTree> arguments, VisitorState state
    ) {
        return arguments.size() != 1 || isText(arguments.getFirst(), state)
            ? arguments
            : inPlace(ASTHelpers.stripParentheses(arguments.getFirst()), state);
    }

    private static List<? extends ExpressionTree> inPlace(ExpressionTree command, VisitorState state) {
        return switch (command) {
            case NewArrayTree array -> Optional.ofNullable(array.getInitializers()).orElse(List.of());
            case MethodInvocationTree list when LIST.matches(list, state) -> list.getArguments();
            default -> List.of();
        };
    }

    private static boolean isScript(List<? extends ExpressionTree> command, int index, VisitorState state) {
        boolean flagged = constant(command.get(index - 1)).filter(SCRIPT_FLAG.asMatchPredicate()).isPresent();
        boolean shell = command.subList(0, index - 1).stream()
            .map(AirnessCommandArgumentsAreSeparate::constant)
            .flatMap(Optional::stream)
            .map(program -> PATH.matcher(program).replaceFirst(""))
            .anyMatch(SHELLS::contains);
        return flagged && shell && built(command.get(index), state).isPresent();
    }

    private static boolean builtAroundASpace(ExpressionTree element, VisitorState state) {
        return built(element, state)
            .filter(parts -> parts.stream().anyMatch(part -> part.chars().anyMatch(Character::isWhitespace)))
            .isPresent();
    }

    /**
     * The constant parts a string is built from, when it is built in place from at least one value: the
     * operands of a concatenation, or the pattern or separator of a format or a join.
     */
    private static Optional<List<String>> built(ExpressionTree element, VisitorState state) {
        ExpressionTree stripped = ASTHelpers.stripParentheses(element);
        return constant(stripped).isPresent() ? Optional.empty() : parts(stripped, state);
    }

    private static Optional<List<String>> parts(ExpressionTree built, VisitorState state) {
        return switch (built) {
            case BinaryTree concatenation -> constants(operands(concatenation));
            case MethodInvocationTree call when FORMATTED.matches(call, state) ->
                constants(Stream.ofNullable(ASTHelpers.getReceiver(call)));
            case MethodInvocationTree call when FORMAT.matches(call, state) ->
                constants(call.getArguments().stream().limit(1));
            default -> Optional.empty();
        };
    }

    private static Optional<List<String>> constants(Stream<? extends ExpressionTree> trees) {
        return Optional.of(trees.map(AirnessCommandArgumentsAreSeparate::constant).flatMap(Optional::stream).toList());
    }

    private static Stream<ExpressionTree> operands(BinaryTree concatenation) {
        return Stream.of(concatenation.getLeftOperand(), concatenation.getRightOperand())
            .map(ASTHelpers::stripParentheses)
            .flatMap(
                operand -> operand instanceof BinaryTree nested ? operands(nested) : Stream.of(operand)
            );
    }

    private static boolean isText(ExpressionTree argument, VisitorState state) {
        return ASTHelpers.isSameType(ASTHelpers.getType(argument), state.getSymtab().stringType, state);
    }

    private static Optional<String> constant(ExpressionTree tree) {
        return Optional.ofNullable(ASTHelpers.constValue(tree, String.class));
    }
}
