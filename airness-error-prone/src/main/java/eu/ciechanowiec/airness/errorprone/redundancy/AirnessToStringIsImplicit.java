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
import com.sun.source.tree.BinaryTree;
import com.sun.source.tree.CompoundAssignmentTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.ParenthesizedTree;
import com.sun.source.tree.Tree;
import com.sun.source.util.TreePath;
import com.sun.tools.javac.code.Symbol;
import com.sun.tools.javac.code.Type;
import com.sun.tools.javac.code.TypeTag;
import eu.ciechanowiec.airness.errorprone.KnownTypes;
import java.io.Serial;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * Leaves the string conversion of a value to the construct that converts it anyway.
 *
 * <p>String concatenation, {@link String#valueOf(Object)}, {@code append} of a string builder, {@code print}
 * and {@code println} of a print stream or writer, and a {@code %s} conversion of a format all call
 * {@code toString()} on the value they are given, so an explicit call there adds nothing but noise. Reported
 * is such a call on a named receiver: an operand of a concatenation whose other operand is already a
 * {@link String}, the argument of one of those methods, and an argument a constant format consumes only
 * through {@code %s}. A call handed to any other {@link String} parameter converts nothing and is left alone,
 * as are an array, whose {@code toString()} differs from its conversion, a {@code Formattable} value in a
 * format, which formats itself, and {@code super.toString()}. A {@link java.util.UUID} or a number is left alone
 * too, because SpotBugs reads its text as free of the request it was parsed from only where the call is written
 * out. A logger's arguments are the logging rule's.
 */
@BugPattern(
    summary = "The value is converted to a string here anyway, so drop the explicit toString() call",
    severity = BugPattern.SeverityLevel.ERROR
)
public final class AirnessToStringIsImplicit extends BugChecker implements MethodInvocationTreeMatcher {

    @Serial
    private static final long serialVersionUID = 1L;

    private static final String PRINT_STREAM = "java.io.PrintStream";

    private static final String PRINT_WRITER = "java.io.PrintWriter";

    private static final Matcher<ExpressionTree> TO_STRING = MethodMatchers.instanceMethod()
        .anyClass().named("toString").withNoParameters();

    // The text of a type a request is parsed into, which SpotBugs trusts only through a call written out.
    private static final Matcher<ExpressionTree> PARSED = MethodMatchers.instanceMethod()
        .onDescendantOfAny("java.util.UUID", "java.lang.Number").named("toString").withNoParameters();

    private static final Matcher<ExpressionTree> DROPPABLE = Matchers.allOf(TO_STRING, Matchers.not(PARSED));

    private static final Matcher<ExpressionTree> CONVERTING = Matchers.anyOf(
        MethodMatchers.staticMethod().onClass("java.lang.String").named("valueOf").withParameters("java.lang.Object"),
        MethodMatchers.instanceMethod().onDescendantOfAny("java.lang.StringBuilder", "java.lang.StringBuffer")
            .named("append").withParameters("java.lang.String"),
        MethodMatchers.instanceMethod().onDescendantOfAny(PRINT_STREAM, PRINT_WRITER)
            .namedAnyOf("print", "println").withParameters("java.lang.String")
    );

    private static final Matcher<ExpressionTree> FORMATTING = Matchers.anyOf(
        MethodMatchers.staticMethod().onClass("java.lang.String").named("format"),
        MethodMatchers.instanceMethod().onExactClass("java.lang.String").named("formatted"),
        MethodMatchers.instanceMethod().onDescendantOfAny(PRINT_STREAM, PRINT_WRITER, "java.util.Formatter")
            .namedAnyOf("printf", "format")
    );

    private static final int EXPLICIT = 1;

    private static final int FLAGS = 3;

    private static final int CONVERSION = 4;

    private static final String RELATIVE = "<";

    private static final String ALTERNATE = "#";

    private static final String PLAIN_STRING = "s";

    private static final Set<String> NO_ARGUMENT = Set.of("%", "n");

    private static final Pattern SPECIFIER = Pattern.compile(
        "%(?:(\\d+)\\$|(<))?([-#+ 0,(]*)\\d*(?:\\.\\d+)?([tT]?[a-zA-Z%])"
    );

    @Override
    public Description matchMethodInvocation(MethodInvocationTree call, VisitorState state) {
        if (!DROPPABLE.matches(call, state) || !convertible(ASTHelpers.getReceiver(call))) {
            return Description.NO_MATCH;
        }
        TreePath converted = outsideParentheses(state.getPath());
        boolean redundant = switch (converted.getParentPath().getLeaf()) {
            case BinaryTree concatenation -> concatenated(concatenation, converted.getLeaf(), state);
            case CompoundAssignmentTree appended -> appended(appended, state);
            case MethodInvocationTree consumer -> consumedAsString(consumer, converted.getLeaf(), call, state);
            case null, default -> false;
        };
        return redundant ? this.describeMatch(call) : Description.NO_MATCH;
    }

    private static TreePath outsideParentheses(TreePath path) {
        TreePath converted = path;
        while (converted.getParentPath().getLeaf() instanceof ParenthesizedTree) {
            converted = converted.getParentPath();
        }
        return converted;
    }

    private static boolean appended(CompoundAssignmentTree appended, VisitorState state) {
        return appended.getKind() == Tree.Kind.PLUS_ASSIGNMENT && isString(
            ASTHelpers.getType(appended.getVariable()), state
        );
    }

    private static boolean convertible(@Nullable ExpressionTree receiver) {
        return Optional.ofNullable(receiver)
            .filter(named -> !"super".equals(lastName(named)))
            .map(ASTHelpers::getType)
            .filter(type -> !type.hasTag(TypeTag.ARRAY) && !type.isPrimitive())
            .isPresent();
    }

    private static String lastName(ExpressionTree receiver) {
        return switch (receiver) {
            case IdentifierTree identifier -> identifier.getName().toString();
            case MemberSelectTree select -> select.getIdentifier().toString();
            default -> "";
        };
    }

    private static boolean concatenated(BinaryTree concatenation, Tree converted, VisitorState state) {
        ExpressionTree other = converted.equals(concatenation.getLeftOperand())
            ? concatenation.getRightOperand() : concatenation.getLeftOperand();
        boolean otherIsCall = ASTHelpers.stripParentheses(other) instanceof MethodInvocationTree invocation
            && TO_STRING.matches(invocation, state);
        return concatenation.getKind() == Tree.Kind.PLUS && !otherIsCall
            && isString(ASTHelpers.getType(other), state);
    }

    private static boolean consumedAsString(
        MethodInvocationTree consumer, Tree converted, MethodInvocationTree call, VisitorState state
    ) {
        boolean formattable = KnownTypes.isAnyOf(
            ASTHelpers.getType(ASTHelpers.getReceiver(call)), List.of("java.util.Formattable"), state
        );
        boolean formatted = !formattable && FORMATTING.matches(consumer, state)
            && formattedAsString(consumer, converted);
        boolean converting = CONVERTING.matches(consumer, state) || formatted;
        return consumer.getArguments().contains(converted) && converting;
    }

    private static boolean formattedAsString(MethodInvocationTree consumer, Tree converted) {
        Symbol.MethodSymbol method = ASTHelpers.getSymbol(consumer);
        int values = method.getParameters().size() - 1;
        int position = consumer.getArguments().indexOf(converted) - values;
        Optional<ExpressionTree> format = values > 0
            ? Optional.of(consumer.getArguments().get(values - 1))
            : Optional.ofNullable(ASTHelpers.getReceiver(consumer));
        return method.isVarArgs() && position >= 0 && format
            .map(template -> ASTHelpers.constValue(template, String.class))
            .map(template -> onlyAsString(template, position))
            .orElse(false);
    }

    /**
     * Whether a format consumes the value at a position, and only through a plain {@code %s} or {@code %S}.
     *
     * @param format   the constant format
     * @param position the zero-based position of the value among the format's arguments
     * @return whether every specifier reading the value converts it as a string
     */
    static boolean onlyAsString(String format, int position) {
        List<String> conversions = new ArrayList<>();
        Cursor cursor = new Cursor(0, -1);
        for (MatchResult specifier : SPECIFIER.matcher(format).results().toList()) {
            cursor = cursor.after(specifier);
            if (cursor.last() == position) {
                conversions.add(conversion(specifier));
            }
        }
        return !conversions.isEmpty() && conversions.stream().allMatch(PLAIN_STRING::equalsIgnoreCase);
    }

    private static String conversion(MatchResult specifier) {
        String conversion = specifier.group(CONVERSION);
        return specifier.group(FLAGS).contains(ALTERNATE) ? ALTERNATE + conversion : conversion;
    }

    private static boolean isString(@Nullable Type type, VisitorState state) {
        return Optional.ofNullable(type)
            .filter(known -> ASTHelpers.isSameType(known, state.getSymtab().stringType, state))
            .isPresent();
    }

    /**
     * Where the reading of a format stands: the position the next ordinary specifier reads, and the one the
     * last specifier read.
     *
     * @param next the position the next ordinary specifier reads
     * @param last the position the last specifier read, or {@code -1} before any
     */
    private record Cursor(int next, int last) {

        Cursor after(MatchResult specifier) {
            Optional<Integer> explicit = Optional.ofNullable(specifier.group(EXPLICIT)).map(Integer::parseInt);
            boolean relative = RELATIVE.equals(specifier.group(EXPLICIT + 1));
            boolean consumes = !NO_ARGUMENT.contains(specifier.group(CONVERSION));
            Cursor moved = relative ? this : new Cursor(this.next + 1, this.next);
            return explicit.map(index -> new Cursor(this.next, index - 1)).orElse(consumes ? moved : this.unread());
        }

        private Cursor unread() {
            return new Cursor(this.next, -1);
        }
    }
}
