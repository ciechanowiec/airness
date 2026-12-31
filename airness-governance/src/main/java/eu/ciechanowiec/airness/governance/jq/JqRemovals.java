package eu.ciechanowiec.airness.governance.jq;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntPredicate;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;

/**
 * Finds every condition and every listed value that can be taken out of a jq module, one at a time: an operand of
 * {@code and} and {@code or}, a value of a list, which commas part, and the condition of an {@code if}, which becomes
 * {@code false}, and {@code true} as well where no other condition follows it.
 *
 * <p>An operand reaches as far as the brackets around it and the operators that bind less let it. The entries of an
 * object are left alone, because a comma there parts the fields of one value.
 */
@UtilityClass
public final class JqRemovals {

    private static final Pattern SPACE = Pattern.compile("\\s++");
    private static final int SHOWN = 60;
    private static final Set<String> CONDITIONAL = Set.of("if", "elif");
    private static final Set<String> BRANCHES = Set.of("then", "elif", "else");
    // What bounds a value of a list, and what bounds an operand besides.
    private static final Set<String> LIST = Set.of(",", "|", ";", ":", "then", "elif", "else");
    private static final Set<String> DISJUNCTION = union(
        LIST, Set.of("or", "//", "=", "|=", "+=", "-=", "*=", "/=", "%=", "//=")
    );
    private static final Map<String, Set<String>> BOUNDS = Map.of(
        ",", LIST, "or", DISJUNCTION, "and", union(DISJUNCTION, Set.of("and"))
    );

    /**
     * Every removal a module offers.
     *
     * @param module the module, which jq compiles
     * @return the removals, in the order of the operators and conditions
     */
    public static List<JqRemoval> of(String module) {
        List<JqLexeme> parts = JqLexeme.of(module);
        return IntStream.range(0, parts.size()).boxed()
            .flatMap(index -> new Place(module, parts, index).removals()).toList();
    }

    private static Set<String> union(Set<String> first, Set<String> second) {
        return Stream.concat(first.stream(), second.stream()).collect(Collectors.toUnmodifiableSet());
    }

    /**
     * One lexeme of a module.
     *
     * @param module the module
     * @param parts  its lexemes
     * @param index  the lexeme
     */
    private record Place(String module, List<JqLexeme> parts, int index) {

        private Stream<JqRemoval> removals() {
            JqLexeme here = this.parts.get(this.index);
            boolean operator = BOUNDS.containsKey(here.text())
                && !(LIST.contains(here.text()) && JqLexeme.OBJECT.equals(here.inside()));
            Stream<JqRemoval> operands = operator ? this.operands(here) : Stream.empty();
            return CONDITIONAL.contains(here.text()) ? this.conditions(here) : operands;
        }

        // The operand behind the operator, and the one ahead of it unless the same operator stands ahead of that.
        private Stream<JqRemoval> operands(JqLexeme here) {
            Set<String> bounds = BOUNDS.getOrDefault(here.text(), LIST);
            int before = IntStream.iterate(this.index - 1, at -> at >= 0, at -> at - 1)
                .filter(this.bound(here.depth(), bounds)).findFirst().orElse(-1);
            int after = this.next(this.index, here.depth(), bounds);
            JqRemoval behind = this.without(this.index + 1, after, this.end(this.index - 1), this.end(after - 1));
            JqRemoval ahead = this.without(before + 1, this.index, this.start(before + 1), this.start(this.index + 1));
            boolean joined = before >= 0 && here.depth() == this.parts.get(before).depth()
                && here.text().equals(this.parts.get(before).text());
            return joined ? Stream.of(behind) : Stream.of(ahead, behind);
        }

        // An if stands outside the depth of its branches, and an elif at it.
        private Stream<JqRemoval> conditions(JqLexeme here) {
            int depth = BRANCHES.contains(here.text()) ? here.depth() : here.depth() + 1;
            int then = this.next(this.index, depth, BRANCHES);
            boolean last = !"elif".equals(this.parts.get(this.next(then, depth, BRANCHES)).text());
            return Stream.of("false", "true").limit(last ? 2 : 1).map(
                value -> new JqRemoval(
                    this.line(this.index + 1), "with " + value + " in place of " + this.shown(this.index + 1, then),
                    this.start(this.index + 1), this.end(then - 1), value
                )
            );
        }

        // The next lexeme that is one of several at the depth, or that closes the brackets around it.
        private int next(int from, int depth, Set<String> texts) {
            return IntStream.range(from + 1, this.parts.size()).filter(this.bound(depth, texts)).findFirst()
                .orElse(this.parts.size());
        }

        private IntPredicate bound(int depth, Set<String> texts) {
            return at -> {
                JqLexeme part = this.parts.get(at);
                boolean named = part.depth() == depth && texts.contains(part.text());
                return named || part.depth() < depth;
            };
        }

        private JqRemoval without(int from, int to, int start, int end) {
            return new JqRemoval(this.line(from), "without " + this.shown(from, to), start, end, "");
        }

        private int start(int at) {
            return this.parts.get(at).start();
        }

        private int end(int at) {
            return this.parts.get(at).end();
        }

        private int line(int at) {
            return 1 + Math.toIntExact(
                this.module.substring(0, this.start(at)).chars().filter(each -> each == '\n').count()
            );
        }

        // The lexemes on one line, cut where that is long.
        private String shown(int from, int to) {
            String line = SPACE.matcher(this.module.substring(this.start(from), this.end(to - 1))).replaceAll(" ");
            return '`' + (line.length() > SHOWN ? line.substring(0, SHOWN) + "..." : line) + '`';
        }
    }
}
