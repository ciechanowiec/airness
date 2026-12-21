package eu.ciechanowiec.airness.errorprone;

import com.google.errorprone.BugPattern;
import com.google.errorprone.VisitorState;
import com.google.errorprone.bugpatterns.BugChecker;
import com.google.errorprone.bugpatterns.BugChecker.MethodInvocationTreeMatcher;
import com.google.errorprone.bugpatterns.BugChecker.NewClassTreeMatcher;
import com.google.errorprone.matchers.Description;
import com.google.errorprone.matchers.Matcher;
import com.google.errorprone.matchers.method.MethodMatchers;
import com.google.errorprone.util.ASTHelpers;
import com.google.errorprone.util.TargetType;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.ReturnTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.VariableTree;
import com.sun.tools.javac.code.Symbol;
import java.io.Serial;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Calls the current JDK method where an older call says the same with more ceremony.
 *
 * <p>Reported are {@link Math#random()}, {@link Process#waitFor(long, java.util.concurrent.TimeUnit)}, a
 * {@code StringReader}
 * created only to be read as a {@code Reader}, {@code StandardCharsets.UTF_8} passed to a
 * {@code Files} method whose default is already UTF-8, a {@link String} built from
 * {@code Files.readAllBytes}, which {@code Files.readString} reads in one call, and the bytes of a
 * {@link String} handed to {@code Files.write}, which {@code Files.writeString} writes in one call.
 */
@BugPattern(
    summary = "Use the current JDK form of this call",
    severity = BugPattern.SeverityLevel.ERROR
)
public final class AirnessJdkApiHasAModernForm extends BugChecker
                                               implements MethodInvocationTreeMatcher, NewClassTreeMatcher {

    @Serial
    private static final long serialVersionUID = 1L;

    private static final String FILES = "java.nio.file.Files";

    private static final String CHARSET = "java.nio.charset.Charset";

    private static final Matcher<ExpressionTree> RANDOM = MethodMatchers.staticMethod()
        .onClass("java.lang.Math").named("random").withNoParameters();

    private static final Matcher<ExpressionTree> WAIT_FOR = MethodMatchers.instanceMethod()
        .onDescendantOf("java.lang.Process").named("waitFor")
        .withParameters("long", "java.util.concurrent.TimeUnit");

    private static final Matcher<ExpressionTree> READ_ALL_BYTES = MethodMatchers.staticMethod()
        .onClass(FILES).named("readAllBytes");

    private static final Matcher<ExpressionTree> WRITE = MethodMatchers.staticMethod()
        .onClass(FILES).named("write");

    private static final Matcher<ExpressionTree> GET_BYTES = MethodMatchers.instanceMethod()
        .onExactClass("java.lang.String").named("getBytes");

    private static final Map<String, Integer> CHARSET_POSITION = Map.of(
        "lines", 1, "readString", 1, "readAllLines", 1, "newBufferedReader", 1,
        "newBufferedWriter", 1, "write", 2, "writeString", 2
    );

    @Override
    public Description matchMethodInvocation(MethodInvocationTree call, VisitorState state) {
        return Finding.first(
            new Finding(RANDOM.matches(call, state), "Draw from ThreadLocalRandom.current() rather than Math.random()"),
            new Finding(
                WAIT_FOR.matches(call, state), "Pass a Duration to waitFor rather than an amount and a TimeUnit"
            ),
            new Finding(redundantCharset(call), "Files reads and writes UTF-8 by default; drop StandardCharsets.UTF_8"),
            new Finding(writesText(call, state), "Write the text with Files.writeString rather than its bytes")
        ).map(message -> this.message(call, message)).orElse(Description.NO_MATCH);
    }

    @Override
    public Description matchNewClass(NewClassTree creation, VisitorState state) {
        boolean stringReader = Optional.ofNullable(creation.getClassBody()).isEmpty()
            && Optional.ofNullable(ASTHelpers.getType(creation))
                .filter(created -> created.tsym.getQualifiedName().contentEquals("java.io.StringReader")).isPresent()
            && creation.getArguments().size() == 1;
        return Finding.first(
            new Finding(stringReader && readAsReader(state), "Create the reader with Reader.of(text)"),
            new Finding(readsText(creation, state), "Read the text with Files.readString rather than its bytes")
        ).map(message -> this.message(creation, message)).orElse(Description.NO_MATCH);
    }

    private static boolean readsText(NewClassTree creation, VisitorState state) {
        List<? extends ExpressionTree> arguments = creation.getArguments();
        boolean plain = Optional.ofNullable(creation.getClassBody()).isEmpty()
            && ASTHelpers.getSymbol(creation).owner.getQualifiedName().contentEquals("java.lang.String");
        boolean fromFile = !arguments.isEmpty()
            && READ_ALL_BYTES.matches(ASTHelpers.stripParentheses(arguments.getFirst()), state);
        boolean decoded = arguments.size() == 1 || charsetSecond(arguments, state);
        return plain && fromFile && decoded;
    }

    private static boolean charsetSecond(List<? extends ExpressionTree> arguments, VisitorState state) {
        return arguments.size() == 2 && charset(arguments.getLast(), state);
    }

    private static boolean writesText(MethodInvocationTree call, VisitorState state) {
        boolean writes = WRITE.matches(call, state) && call.getArguments().size() > 1;
        return writes && encodedText(call.getArguments().get(1), state);
    }

    private static boolean encodedText(ExpressionTree bytes, VisitorState state) {
        return ASTHelpers.stripParentheses(bytes) instanceof MethodInvocationTree encoding
            && GET_BYTES.matches(encoding, state) && encodedWithCharset(encoding, state);
    }

    private static boolean encodedWithCharset(MethodInvocationTree encoding, VisitorState state) {
        return encoding.getArguments().isEmpty() || charset(encoding.getArguments().getFirst(), state);
    }

    private static boolean charset(ExpressionTree argument, VisitorState state) {
        return KnownTypes.isAnyOf(ASTHelpers.getType(argument), List.of(CHARSET), state);
    }

    private static boolean readAsReader(VisitorState state) {
        Tree parent = state.getPath().getParentPath().getLeaf();
        boolean returnedOrStored = parent instanceof ReturnTree || parent instanceof VariableTree;
        return returnedOrStored && Optional.ofNullable(TargetType.targetType(state))
            .map(target -> target.type().tsym.getQualifiedName().contentEquals("java.io.Reader"))
            .orElse(false);
    }

    private static boolean redundantCharset(MethodInvocationTree call) {
        Symbol.MethodSymbol method = ASTHelpers.getSymbol(call);
        boolean files = method.owner.getQualifiedName().contentEquals(FILES);
        return files && Optional.ofNullable(CHARSET_POSITION.get(method.getSimpleName().toString()))
            .filter(position -> call.getArguments().size() > position)
            .map(position -> ASTHelpers.getSymbol(call.getArguments().get(position)))
            .filter(charset -> charset.getSimpleName().contentEquals("UTF_8"))
            .filter(charset -> charset.owner.getQualifiedName().contentEquals("java.nio.charset.StandardCharsets"))
            .isPresent();
    }

    private Description message(ExpressionTree tree, String message) {
        return this.buildDescription(tree).setMessage(message).build();
    }
}
