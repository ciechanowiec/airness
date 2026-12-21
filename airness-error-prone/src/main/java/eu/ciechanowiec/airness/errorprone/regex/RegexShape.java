package eu.ciechanowiec.airness.errorprone.regex;

import eu.ciechanowiec.airness.errorprone.regex.RegexTokens.Kind;
import eu.ciechanowiec.airness.errorprone.regex.RegexTokens.Token;
import eu.ciechanowiec.airness.errorprone.regex.RegexTokens.UnreadableException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Finds the parts of a regular expression a plainer spelling says equally.
 *
 * <p>Reported are an escape of a character that needs none where it stands, a member a character class lists
 * twice, a class of one letter, digit or predefined class, an alternation of single characters, an empty
 * branch inside an alternation, and a non-capturing group that neither repeats a sequence nor bounds an
 * alternation. An expression that does not compile, that reads whitespace as a comment, or that is read
 * literally is not judged.
 */
final class RegexShape {

    private static final int UNJUDGED_FLAGS = Pattern.COMMENTS | Pattern.LITERAL;

    private static final Pattern INLINE_COMMENTS = Pattern.compile("\\(\\?[a-zA-Z-]*x");

    private static final Set<Kind> CHARACTERS = EnumSet.of(Kind.LITERAL, Kind.ESCAPE, Kind.CLASSABLE);

    private final List<Token> tokens;

    private final List<String> findings;

    private final AtomicInteger position;

    private RegexShape(List<Token> tokens, List<String> findings) {
        this.tokens = tokens;
        this.findings = findings;
        this.position = new AtomicInteger();
    }

    /**
     * The simplifications an expression allows, each as a message.
     *
     * @param regex the expression
     * @param flags the flags it is compiled with
     * @return the messages, in the order the expression reads
     */
    static List<String> findings(String regex, int flags) {
        boolean judged = (flags & UNJUDGED_FLAGS) == 0 && !INLINE_COMMENTS.matcher(regex).find()
            && compiles(regex, flags);
        List<String> findings = new ArrayList<>();
        try {
            Optional.of(regex).filter(_ -> judged).ifPresent(
                read -> new RegexShape(RegexTokens.read(read, findings), findings).whole()
            );
        } catch (UnreadableException _) {
            findings.clear();
        }
        return List.copyOf(findings);
    }

    private static boolean compiles(String regex, int flags) {
        try {
            return Pattern.compile(regex, flags).pattern().equals(regex);
        } catch (PatternSyntaxException _) {
            return false;
        }
    }

    private void whole() {
        this.alternation();
        if (this.position.get() != this.tokens.size()) {
            throw new UnreadableException();
        }
    }

    private List<List<Item>> alternation() {
        List<List<Item>> branches = new ArrayList<>();
        branches.add(new ArrayList<>());
        while (this.open()) {
            this.place(this.tokens.get(this.position.getAndIncrement()), branches);
        }
        this.judge(branches);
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

    private void judge(List<List<Item>> branches) {
        this.report(
            emptyBranch(branches), "An empty branch of an alternation matches only the empty string, so remove it"
        );
        this.report(
            singleCharacters(branches),
            "An alternation of single characters is a character class, so list them in brackets"
        );
        boolean whole = branches.size() == 1 && branches.getFirst().size() == 1;
        branches.stream()
            .flatMap(List::stream)
            .filter(item -> item.token().kind() == Kind.NON_CAPTURING)
            .map(item -> needlessGroup(item, whole))
            .flatMap(Optional::stream)
            .forEach(problem -> this.findings.add("The non-capturing group " + problem + ", so drop it"));
    }

    private void report(boolean present, String message) {
        if (present) {
            this.findings.add(message);
        }
    }

    private static boolean emptyBranch(List<List<Item>> branches) {
        long empty = branches.stream().filter(List::isEmpty).count();
        boolean inner = branches.size() > 2 && branches.subList(1, branches.size() - 1).stream().anyMatch(
            List::isEmpty
        );
        return branches.size() > 1 && (empty > 1 || inner);
    }

    private static boolean singleCharacters(List<List<Item>> branches) {
        return branches.size() > 1 && branches.stream().allMatch(
            branch -> branch.size() == 1 && branch.getFirst().quantifier().isEmpty()
                && CHARACTERS.contains(branch.getFirst().token().kind())
        );
    }

    private static Optional<String> needlessGroup(Item group, boolean whole) {
        boolean repeated = !group.quantifier().isEmpty();
        return group.body().size() > 1
            ? Optional.of("spans the whole enclosing pattern").filter(_ -> !repeated && whole)
            : needlessSequence(group.body().getFirst(), repeated);
    }

    private static Optional<String> needlessSequence(List<Item> sequence, boolean repeated) {
        boolean judged = !sequence.isEmpty() && sequence.stream().noneMatch(item -> item.token().kind() == Kind.FLAGS);
        boolean single = sequence.size() == 1 && (!repeated || sequence.getFirst().repeatable());
        Optional<String> problem = single
            ? Optional.of("wraps a single element")
            : Optional.of("neither repeats nor bounds an alternation").filter(_ -> !repeated);
        return problem.filter(_ -> judged);
    }

    /**
     * One element of a sequence: a token, or a group with the branches of its body, and what repeats it.
     *
     * @param token      the token, or the opening of a group
     * @param body       the branches of a group, empty for a token
     * @param quantifier what repeats the element, empty when nothing does
     */
    private record Item(Token token, List<List<Item>> body, String quantifier) {

        Item quantified(String added) {
            return new Item(this.token, this.body, this.quantifier + added);
        }

        boolean repeatable() {
            return this.quantifier.isEmpty() && this.token.kind() != Kind.QUOTE;
        }
    }
}
