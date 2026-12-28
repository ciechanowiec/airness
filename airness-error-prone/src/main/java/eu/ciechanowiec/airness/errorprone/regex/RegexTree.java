package eu.ciechanowiec.airness.errorprone.regex;

import eu.ciechanowiec.airness.errorprone.regex.RegexTokens.Kind;
import eu.ciechanowiec.airness.errorprone.regex.RegexTokens.Token;
import eu.ciechanowiec.airness.errorprone.regex.RegexTokens.UnreadableException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * The structure of a regular expression: the branches of its alternation, one when it has none, each a sequence of
 * items whose groups hold branches of their own.
 */
final class RegexTree {

    private static final int UNJUDGED_FLAGS = Pattern.COMMENTS | Pattern.LITERAL;

    private static final Pattern INLINE_COMMENTS = Pattern.compile("\\(\\?[a-zA-Z-]*x");

    private final List<Token> tokens;

    private final AtomicInteger position;

    private RegexTree(List<Token> tokens) {
        this.tokens = tokens;
        this.position = new AtomicInteger();
    }

    /**
     * Reads an expression into its branches. One that does not compile, that reads whitespace as a comment, that is
     * read literally, or that holds a construct the reading does not follow has none to give.
     *
     * @param regex    the expression
     * @param flags    the flags it is compiled with
     * @param findings where an escape or a character class that could be plainer is reported
     * @return the branches, empty for an expression that is not judged
     */
    static Optional<List<List<Item>>> branches(String regex, int flags, List<String> findings) {
        boolean judged = (flags & UNJUDGED_FLAGS) == 0 && !INLINE_COMMENTS.matcher(regex).find()
            && compiles(regex, flags);
        try {
            return Optional.of(regex).filter(_ -> judged).map(
                read -> new RegexTree(RegexTokens.read(read, findings)).whole()
            );
        } catch (UnreadableException _) {
            return Optional.empty();
        }
    }

    private static boolean compiles(String regex, int flags) {
        try {
            return Pattern.compile(regex, flags).pattern().equals(regex);
        } catch (PatternSyntaxException _) {
            return false;
        }
    }

    private List<List<Item>> whole() {
        List<List<Item>> branches = this.alternation();
        if (this.position.get() != this.tokens.size()) {
            throw new UnreadableException();
        }
        return branches;
    }

    private List<List<Item>> alternation() {
        List<List<Item>> branches = new ArrayList<>();
        branches.add(new ArrayList<>());
        while (this.open()) {
            this.place(this.tokens.get(this.position.getAndIncrement()), branches);
        }
        return branches;
    }

    private boolean open() {
        int at = this.position.get();
        return at < this.tokens.size() && this.tokens.get(at).kind() != Kind.CLOSE;
    }

    private void place(Token token, List<List<Item>> branches) {
        List<Item> branch = branches.getLast();
        switch (token.kind()) {
            case BAR -> branches.add(new ArrayList<>());
            case QUANTIFIER -> branch.add(branch.removeLast().quantified(token.text()));
            case NON_CAPTURING, GROUP -> branch.add(this.group(token));
            default -> branch.add(new Item(token, List.of(), ""));
        }
    }

    private Item group(Token opening) {
        List<List<Item>> body = this.alternation();
        this.position.incrementAndGet();
        return new Item(opening, body, "");
    }

    /**
     * One element of a sequence: a token, or a group with the branches of its body, and what repeats it.
     *
     * @param token      the token, or the opening of a group
     * @param body       the branches of a group, empty for a token
     * @param quantifier what repeats the element, empty when nothing does
     */
    record Item(Token token, List<List<Item>> body, String quantifier) {

        Item quantified(String added) {
            return new Item(this.token, this.body, this.quantifier + added);
        }

        boolean repeatable() {
            return this.quantifier.isEmpty() && this.token.kind() != Kind.QUOTE;
        }
    }
}
