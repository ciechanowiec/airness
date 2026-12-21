package eu.ciechanowiec.airness.errorprone.regex;

import java.io.Serial;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Splits a regular expression into the tokens that make up its structure, judging escapes and character classes
 * as it reads them.
 *
 * <p>Each token is the longest construct of {@link Pattern} that starts where the reading stands: a quotation,
 * a predefined or property class, an escape naming a character by number or a control letter, a back reference
 * or an assertion, an escape of a single character, inline flags, a group opening or closing, a bar, a
 * quantifier, or one character. A character class is read whole, its members by the rules that hold inside it,
 * and stands in the result as one opaque token.
 */
final class RegexTokens {

    private static final String OUTSIDE_NEEDED = "\\.^$|?*+()[{#";

    private static final String INSIDE_NEEDED = "\\[]^-&#";

    private static final String NEGATION = "^";

    private static final String DASH = "-";

    private static final String OPEN_RANGE = "-]";

    private static final Pattern PUNCTUATION = Pattern.compile("\\p{Punct}");

    private static final Set<Kind> RANGE_ENDS = EnumSet.of(Kind.LITERAL, Kind.ESCAPE, Kind.OPAQUE);

    private static final Set<Kind> KEYED = EnumSet.of(Kind.LITERAL, Kind.ESCAPE, Kind.CLASSABLE, Kind.RANGE);

    private static final List<Rule> SHARED = List.of(
        new Rule(Kind.QUOTE, "\\\\Q.*?(?:\\\\E|$)"),
        new Rule(Kind.CLASSABLE, "\\\\[pP](?:\\{[^}]*}|.)|\\\\[dDsSwWhHvV]"),
        new Rule(
            Kind.OPAQUE,
            "\\\\(?:[xN]\\{[^}]*}|x\\p{XDigit}{2}|u\\p{XDigit}{4}|0[0-7]{1,3}|c.|k<[^>]*>|b\\{[^}]*}"
                + "|[1-9]\\d*|\\p{Alpha})"
        ),
        new Rule(Kind.ESCAPE, "\\\\.")
    );

    private static final List<Rule> OUTSIDE = Stream.concat(
        SHARED.stream(), Stream.of(
            new Rule(Kind.FLAGS, "\\(\\?[a-zA-Z-]*\\)"),
            new Rule(Kind.NON_CAPTURING, "\\(\\?:"),
            new Rule(Kind.GROUP, "\\((?:\\?(?:[a-zA-Z-]+:|[=!>]|<[=!]|<\\p{Alpha}\\p{Alnum}*>))?"),
            new Rule(Kind.CLOSE, "\\)"),
            new Rule(Kind.BAR, "\\|"),
            new Rule(Kind.QUANTIFIER, "(?:[*+?]|\\{\\d+(?:,\\d*)?})[?+]?"),
            new Rule(Kind.CLASS_OPEN, "\\["),
            new Rule(Kind.OPAQUE, "[.^$]"),
            new Rule(Kind.LITERAL, ".")
        )
    ).toList();

    private static final List<Rule> INSIDE = Stream.concat(
        SHARED.stream(), Stream.of(
            new Rule(Kind.INTERSECTION, "&&"),
            new Rule(Kind.CLASS_OPEN, "\\["),
            new Rule(Kind.CLASS_CLOSE, "]"),
            new Rule(Kind.LITERAL, ".")
        )
    ).toList();

    private final String regex;

    private final List<String> findings;

    private final AtomicInteger index;

    private RegexTokens(String regex, List<String> findings) {
        this.regex = regex;
        this.findings = findings;
        this.index = new AtomicInteger();
    }

    /**
     * Reads an expression into its tokens.
     *
     * @param regex    an expression that compiles
     * @param findings where an escape or a character class that could be plainer is reported
     * @return the tokens, a character class standing as one opaque token
     * @throws UnreadableException if the expression holds a construct the reading does not follow
     */
    static List<Token> read(String regex, List<String> findings) {
        RegexTokens reading = new RegexTokens(regex, findings);
        List<Token> tokens = new ArrayList<>();
        while (reading.index.get() < regex.length()) {
            tokens.add(reading.outside());
        }
        return tokens;
    }

    private Token outside() {
        Token token = this.next(OUTSIDE);
        return switch (token.kind()) {
            case CLASS_OPEN -> this.characterClass(this.index.get() - 1);
            case ESCAPE -> this.escaped(token, OUTSIDE_NEEDED, "outside");
            default -> token;
        };
    }

    private Token inside() {
        Token token = this.next(INSIDE);
        return token.kind() == Kind.ESCAPE ? this.escaped(token, INSIDE_NEEDED, "inside") : token;
    }

    private Token next(List<Rule> rules) {
        Token token = rules.stream()
            .map(rule -> rule.at(this.regex, this.index.get()))
            .flatMap(Optional::stream)
            .findFirst()
            .orElseThrow(UnreadableException::new);
        this.index.addAndGet(token.text().length());
        return token;
    }

    private Token escaped(Token token, String needed, String where) {
        String character = token.text().substring(1);
        boolean redundant = PUNCTUATION.matcher(character).matches() && !needed.contains(character);
        if (redundant) {
            this.findings.add(
                "The escape " + token.text() + " needs no backslash " + where + " a character class, so write "
                    + character + " alone"
            );
        }
        return token;
    }

    private Token characterClass(int start) {
        boolean negated = this.regex.startsWith(NEGATION, this.index.get());
        this.index.addAndGet(negated ? NEGATION.length() : 0);
        List<Token> members = new ArrayList<>();
        for (Token token = this.inside(); token.kind() != Kind.CLASS_CLOSE; token = this.inside()) {
            members.add(this.member(token));
        }
        if (members.isEmpty()) {
            throw new UnreadableException();
        }
        this.judgeClass(negated, members);
        return new Token(Kind.OPAQUE, this.regex.substring(start, this.index.get()));
    }

    private Token member(Token token) {
        Token member = token.kind() == Kind.CLASS_OPEN ? this.characterClass(this.index.get() - 1) : token;
        int at = this.index.get();
        boolean ranged = this.regex.startsWith(DASH, at) && !this.regex.startsWith(OPEN_RANGE, at);
        return ranged ? this.range(member) : member;
    }

    private Token range(Token low) {
        int start = this.index.get() - low.text().length();
        this.index.addAndGet(DASH.length());
        Token high = this.inside();
        if (!RANGE_ENDS.contains(low.kind()) || !RANGE_ENDS.contains(high.kind())) {
            throw new UnreadableException();
        }
        return new Token(Kind.RANGE, this.regex.substring(start, this.index.get()));
    }

    private void judgeClass(boolean negated, List<Token> members) {
        if (members.stream().anyMatch(member -> member.kind() == Kind.INTERSECTION)) {
            return;
        }
        Map<String, Long> counts = members.stream()
            .filter(member -> KEYED.contains(member.kind()))
            .collect(Collectors.groupingBy(Token::key, LinkedHashMap::new, Collectors.counting()));
        counts.entrySet().stream()
            .filter(count -> count.getValue() > 1)
            .map(Map.Entry::getKey)
            .forEach(key -> this.findings.add("The character class lists " + key + " twice, so list it once"));
        boolean single = !negated && members.size() == 1 && standsAlone(members.getFirst());
        if (single) {
            this.findings.add(
                "A character class of the one member " + members.getFirst().text()
                    + " matches what the member does alone, so drop the brackets"
            );
        }
    }

    private static boolean standsAlone(Token member) {
        return switch (member.kind()) {
            case CLASSABLE -> true;
            case LITERAL -> Character.isLetterOrDigit(member.text().codePointAt(0));
            default -> false;
        };
    }

    /**
     * What a token is.
     */
    enum Kind {

        QUOTE, CLASSABLE, OPAQUE, ESCAPE, FLAGS, NON_CAPTURING, GROUP, CLOSE, BAR, QUANTIFIER, CLASS_OPEN, LITERAL,
        INTERSECTION, CLASS_CLOSE, RANGE
    }

    /**
     * One construct of an expression, as it is written.
     *
     * @param kind what the construct is
     * @param text how it is written
     */
    record Token(Kind kind, String text) {

        /**
         * What the token matches as a member of a character class, so that two spellings of one character
         * compare equal.
         *
         * @return the character an escape stands for, or the text of any other token
         */
        String key() {
            return this.kind == Kind.ESCAPE ? this.text.substring(1) : this.text;
        }
    }

    private record Rule(Kind kind, Pattern pattern) {

        Rule(Kind kind, String pattern) {
            this(kind, Pattern.compile(pattern, Pattern.DOTALL));
        }

        Optional<Token> at(String regex, int index) {
            Matcher matcher = this.pattern.matcher(regex).region(index, regex.length());
            return Optional.of(matcher).filter(Matcher::lookingAt).map(found -> new Token(this.kind, found.group()));
        }
    }

    /**
     * Stops reading at a construct the reading does not follow, which leaves the expression unjudged.
     */
    static final class UnreadableException extends RuntimeException {

        @Serial
        private static final long serialVersionUID = 1L;
    }
}
