package eu.ciechanowiec.airness.governance.java;

import java.util.Optional;
import java.util.function.Predicate;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.experimental.UtilityClass;

/**
 * Tells the code of a Java source apart from the text that merely sits inside it.
 *
 * <p>A rule that reads structure has to read code alone. A fixture in this repository quotes whole Java
 * sources inside a text block, so a scan that took the file at face value would find the annotations,
 * the braces and the calls of the quoted source and report them against the file doing the quoting. The
 * same holds for a brace inside a string literal, which closes nothing and would end a method body
 * early for anything counting braces.
 *
 * <p>Both blanking methods replace what they remove with spaces of the same width and leave every line
 * break in place, so an offset into the result is the same offset into the source, and a line number
 * derived from one is the line number of the other. That is what lets one method find a region and
 * another read it.
 *
 * <p>The two differ in what counts as text. {@link #blanked} removes every literal, which is what a
 * reader of structure wants. {@link #withoutComments} keeps a literal that fits on one line, which is
 * what a rule about the operands of a call has to see, and still removes a text block, that being how a
 * fixture in this repository carries a quoted source.
 */
@UtilityClass
public final class JavaCode {

    /**
     * One alternation over text blocks, string literals, character literals and both comment forms, so
     * whichever starts first consumes the rest. Scanning them separately gets the boundaries wrong in
     * both directions: a "//" inside a string opens no comment, and a quotation mark inside a comment
     * opens no string.
     *
     * <p>The text block branch consumes its own escapes and allows one or two quotation marks that are not
     * a delimiter, so a block embedding its own delimiter stays a single token. Ending it early leaves
     * the rest of the block to be read as live code, which is the failure this class exists to prevent.
     *
     * <p>Every branch reads runs rather than single characters, and reads them possessively. A matcher
     * spends a stack frame on each turn of a group it repeats, so a branch spelled one character at a
     * time costs a frame for every character of the literal it masks, and the depth of the scan comes to
     * follow the length of the source. Every rule that reads Java code reads it through here, so the
     * limit that spelling sets would be the limit of all of them.
     */
    public static final Pattern TOKEN = Pattern.compile(
        "(?s)\"\"\"(?:\\\\.|[^\"\\\\]++|\"{1,2}+(?!\"))*+\"\"\"|\"(?:\\\\.|[^\"\\\\\\n]++)*+\"|'(?:\\\\.|[^'\\\\]++)*+'"
            + "|/\\*.*?\\*/|//[^\\n]*"
    );
    /**
     * A single-type import, which names the fully qualified type it brings into scope.
     */
    public static final Pattern IMPORT = Pattern.compile("(?m)^\\s*import\\s+([\\w.]+)\\s*;");

    /**
     * The annotation that marks a Spring Boot application class.
     */
    public static final Pattern APPLICATION = Pattern.compile("@SpringBootApplication\\b");

    /**
     * The annotation that marks a persistence entity.
     */
    public static final Pattern ENTITY = Pattern.compile("@Entity\\b");

    static final String TEXT_BLOCK = "\"\"\"";

    /**
     * The package declaration of a source, read from code with its comments and literals blanked.
     */
    static final Pattern PACKAGE = Pattern.compile("\\bpackage\\s+([\\w.]+)\\s*;");

    private static final String BLOCK_COMMENT = "/*";
    private static final String LINE_COMMENT = "//";
    private static final char NEWLINE = '\n';
    private static final char SPACE = ' ';

    /**
     * The package a source declares.
     *
     * @param code the source with its comments and literals blanked
     * @return the declared package, or nothing for a source in the unnamed package
     */
    public static Optional<String> packageOf(CharSequence code) {
        Matcher declaration = PACKAGE.matcher(code);
        return declaration.find() ? Optional.of(declaration.group(1)) : Optional.empty();
    }

    /**
     * The source with every literal and every comment blanked out.
     *
     * @param source the source to read
     * @return the source at its original width, carrying code alone
     */
    public static String blanked(CharSequence source) {
        return blank(source, _ -> true);
    }

    /**
     * The source with comments and text blocks blanked out, and one-line literals left in place.
     *
     * @param source the source to read
     * @return the source at its original width, carrying code and its one-line literals
     */
    public static String withoutComments(CharSequence source) {
        return blank(source, JavaCode::quotesAnotherSource);
    }

    /**
     * The source with its comments blanked out and every literal left in place, a text block
     * included.
     *
     * <p>It differs from {@link #withoutComments(CharSequence)} in the one case that method is
     * deliberately blind to. A text block usually quotes some other language, so a rule about Java
     * reads it as prose and blanks it. A rule about what a project writes into a text block cannot,
     * because the text block is the thing it governs.
     *
     * @param source the source to read
     * @return the source at its original width, carrying code and every literal it holds
     */
    static String withLiterals(CharSequence source) {
        return blank(source, JavaCode::comments);
    }

    private static boolean quotesAnotherSource(MatchResult token) {
        return token.group().startsWith(TEXT_BLOCK) || comments(token);
    }

    private static boolean comments(MatchResult token) {
        String text = token.group();
        return text.startsWith(BLOCK_COMMENT) || text.startsWith(LINE_COMMENT);
    }

    private static String blank(CharSequence source, Predicate<MatchResult> removed) {
        StringBuilder result = new StringBuilder(source);
        TOKEN.matcher(source).results().filter(removed).forEach(token -> widen(result, token));
        return result.toString();
    }

    private static void widen(StringBuilder target, MatchResult token) {
        for (int index = token.start(); index < token.end(); index += 1) {
            if (target.charAt(index) != NEWLINE) {
                target.setCharAt(index, SPACE);
            }
        }
    }

    /**
     * The one-based line an offset falls on.
     *
     * @param source the source the offset points into
     * @param offset the offset
     * @return the line number
     */
    public static int lineOf(CharSequence source, int offset) {
        return Math.toIntExact(
            source.subSequence(0, offset).chars().filter(character -> character == NEWLINE).count()
        ) + 1;
    }
}
