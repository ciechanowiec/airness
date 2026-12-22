package eu.ciechanowiec.airness.errorprone.text;

import com.google.errorprone.BugPattern;
import com.google.errorprone.VisitorState;
import com.google.errorprone.bugpatterns.BugChecker;
import com.google.errorprone.bugpatterns.BugChecker.BinaryTreeMatcher;
import com.google.errorprone.bugpatterns.BugChecker.LiteralTreeMatcher;
import com.google.errorprone.matchers.Description;
import com.google.errorprone.util.ASTHelpers;
import com.sun.source.tree.BinaryTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.LiteralTree;
import com.sun.source.tree.Tree;
import com.sun.tools.javac.code.Type;
import eu.ciechanowiec.airness.errorprone.KnownTypes;
import java.io.Serial;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import org.jspecify.annotations.Nullable;

/**
 * Keeps a space between the words a string concatenation joins.
 *
 * <p>A literal that ends in a letter or a digit, joined to a part that starts with one, runs two words together,
 * as {@code "Found" + count + "items"} gives {@code Found3items}. Only a boundary a literal sits on is judged. The
 * other side is a literal, or a value that is not text, such as a number, whose printed form starts and ends with
 * a letter or a digit. A text or character value is passed over, because it may carry its own space. A literal
 * ending in a separator, such as {@code /}, {@code .}, {@code -}, {@code _}, {@code =} or {@code :}, or in the
 * format newline {@code %n}, joins nothing.
 *
 * <p>A boundary is judged only where a literal on it reads as prose: it holds a space or starts with a capital
 * letter. A lower-case fragment such as {@code "item" + index} builds a name, which runs together by design.
 *
 * <p>The compiler joins two adjacent literals into one before any check sees them, so the literals a single
 * constant was written as are read back from its source.
 */
@BugPattern(
    summary = "Put a space between the words this concatenation joins, which otherwise run together",
    severity = BugPattern.SeverityLevel.ERROR
)
public final class AirnessConcatenationKeepsWordsApart extends BugChecker
                                                       implements BinaryTreeMatcher, LiteralTreeMatcher {

    @Serial
    private static final long serialVersionUID = 1L;

    private static final List<String> TEXT = List.of("java.lang.CharSequence");

    private static final int HEXADECIMAL = 16;

    private static final String TEXT_BLOCK = "\"\"\"";

    /**
     * A Unicode escape, which the compiler reads before it reads anything else, unless its backslash is itself
     * escaped.
     */
    private static final Pattern UNICODE_ESCAPE = Pattern.compile("(?<!\\\\)((?:\\\\\\\\)*)\\\\u+(\\p{XDigit}{4})");

    /**
     * A comment, a text block or a string literal, in the order a reader of the source meets them, so a quote
     * inside a comment or a literal starts nothing. The loops over the characters of a literal are possessive,
     * because any other loop over alternatives takes a stack frame for each character, which a long literal
     * exhausts.
     */
    private static final Pattern PIECE = Pattern.compile(
        "//[^\\n]*|/\\*.*?\\*/|\"\"\"(?:[^\"\\\\]|\\\\.|\"(?!\"\"))*+\"\"\"|\"(?:[^\"\\\\\\n]|\\\\.)*+\"",
        Pattern.DOTALL
    );

    @Override
    public Description matchBinary(BinaryTree concatenation, VisitorState state) {
        if (!isConcatenation(concatenation, state)) {
            return Description.NO_MATCH;
        }
        ExpressionTree left = edge(concatenation.getLeftOperand(), BinaryTree::getRightOperand, state);
        ExpressionTree right = edge(concatenation.getRightOperand(), BinaryTree::getLeftOperand, state);
        Optional<String> leftText = text(left);
        Optional<String> rightText = text(right);
        boolean literalBoundary = leftText.filter(AirnessConcatenationKeepsWordsApart::readsAsProse).isPresent()
            || rightText.filter(AirnessConcatenationKeepsWordsApart::readsAsProse).isPresent();
        boolean leftJoins = joins(left, leftText, AirnessConcatenationKeepsWordsApart::endsInAWord, state);
        boolean rightJoins = joins(right, rightText, AirnessConcatenationKeepsWordsApart::startsAWord, state);
        return literalBoundary && leftJoins && rightJoins ? this.describeMatch(concatenation) : Description.NO_MATCH;
    }

    @Override
    public Description matchLiteral(LiteralTree literal, VisitorState state) {
        return Optional.of(literal)
            .filter(constant -> constant.getKind() == Tree.Kind.STRING_LITERAL)
            .map(state::getSourceForNode)
            .filter(source -> source.indexOf('+') >= 0 && piecesRunTogether(source))
            .map(_ -> this.describeMatch(literal))
            .orElse(Description.NO_MATCH);
    }

    /**
     * Whether two of the literals a constant was written as run words together. A constant written as one
     * literal yields one piece and nothing to judge.
     */
    private static boolean piecesRunTogether(String source) {
        String unescaped = UNICODE_ESCAPE.matcher(source).replaceAll(
            escape -> Matcher.quoteReplacement(escape.group(1) + (char) Integer.parseInt(escape.group(2), HEXADECIMAL))
        );
        List<String> pieces = PIECE.matcher(unescaped)
            .results()
            .map(MatchResult::group)
            .filter(token -> token.startsWith("\""))
            .map(AirnessConcatenationKeepsWordsApart::value)
            .toList();
        return IntStream.range(1, pieces.size())
            .anyMatch(index -> runTogether(pieces.get(index - 1), pieces.get(index)));
    }

    private static boolean runTogether(String before, String after) {
        boolean words = endsInAWord(before) && startsAWord(after);
        boolean prose = readsAsProse(before) || readsAsProse(after);
        return words && prose;
    }

    /**
     * The value a string literal or a text block, as written in the source, stands for.
     */
    private static String value(String literal) {
        String body = literal.startsWith(TEXT_BLOCK)
            ? literal.substring(literal.indexOf('\n') + 1, literal.length() - TEXT_BLOCK.length()).stripIndent()
            : literal.substring(1, literal.length() - 1);
        return body.translateEscapes();
    }

    private static boolean isConcatenation(Tree tree, VisitorState state) {
        return tree.getKind() == Tree.Kind.PLUS && ASTHelpers.isSameType(
            ASTHelpers.getType(tree), state.getSymtab().stringType, state
        );
    }

    /**
     * The operand of a chain of concatenations that touches the boundary, found by descending into the side of
     * each nested concatenation that faces it.
     */
    private static ExpressionTree edge(
        ExpressionTree operand, Function<BinaryTree, ExpressionTree> facing, VisitorState state
    ) {
        ExpressionTree stripped = ASTHelpers.stripParentheses(operand);
        return stripped instanceof BinaryTree nested && isConcatenation(nested, state)
            ? edge(facing.apply(nested), facing, state)
            : stripped;
    }

    private static Optional<String> text(ExpressionTree operand) {
        return Optional.ofNullable(ASTHelpers.constValue(operand)).map(String::valueOf);
    }

    /**
     * Whether one side of the boundary carries a word up to it: a constant whose edge character is a letter or
     * a digit, or a value that is neither text nor a character, which prints as a number or a name.
     */
    private static boolean joins(
        ExpressionTree operand, Optional<String> constant, Predicate<String> wordAtEdge, VisitorState state
    ) {
        return constant.map(wordAtEdge::test)
            .orElseGet(() -> printsAWord(ASTHelpers.getType(operand), state));
    }

    private static boolean printsAWord(@Nullable Type type, VisitorState state) {
        return Optional.ofNullable(type)
            .map(state.getTypes()::unboxedTypeOrType)
            .filter(judged -> !ASTHelpers.isSameType(judged, state.getSymtab().charType, state))
            .filter(judged -> !KnownTypes.isAnyOf(judged, TEXT, state))
            .isPresent();
    }

    /**
     * Whether a literal reads as prose rather than as a fragment of a name: it holds a space or starts with a
     * capital letter.
     */
    private static boolean readsAsProse(String value) {
        boolean spaced = value.chars().anyMatch(Character::isWhitespace);
        boolean capitalized = !value.isEmpty() && Character.isUpperCase(value.charAt(0));
        return spaced || capitalized;
    }

    private static boolean endsInAWord(String value) {
        return !value.isEmpty() && !value.endsWith("%n") && Character.isLetterOrDigit(value.charAt(value.length() - 1));
    }

    private static boolean startsAWord(String value) {
        return !value.isEmpty() && Character.isLetterOrDigit(value.charAt(0));
    }
}
