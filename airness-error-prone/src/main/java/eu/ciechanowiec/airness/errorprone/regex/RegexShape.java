package eu.ciechanowiec.airness.errorprone.regex;

import eu.ciechanowiec.airness.errorprone.regex.RegexTokens.Kind;
import eu.ciechanowiec.airness.errorprone.regex.RegexTree.Item;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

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

    private static final Set<Kind> CHARACTERS = EnumSet.of(Kind.LITERAL, Kind.ESCAPE, Kind.CLASSABLE);

    private final List<String> findings;

    private RegexShape(List<String> findings) {
        this.findings = findings;
    }

    /**
     * The simplifications an expression allows, each as a message.
     *
     * @param regex the expression
     * @param flags the flags it is compiled with
     * @return the messages, in the order the expression reads
     */
    static List<String> findings(String regex, int flags) {
        List<String> findings = new ArrayList<>();
        RegexTree.branches(regex, flags, findings).ifPresentOrElse(
            branches -> new RegexShape(findings).alternation(branches), findings::clear
        );
        return List.copyOf(findings);
    }

    private void alternation(List<List<Item>> branches) {
        branches.stream().flatMap(List::stream).map(Item::body).filter(body -> !body.isEmpty())
            .forEach(this::alternation);
        this.judge(branches);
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
}
