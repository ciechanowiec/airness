package eu.ciechanowiec.airness.errorprone.regex;

import eu.ciechanowiec.airness.errorprone.regex.RegexTree.Item;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;

/**
 * Finds the repeated alternations of a regular expression that recurse.
 */
@UtilityClass
final class RegexRecursion {

    private static final Pattern RECURSIVE = Pattern.compile("(?:[*+]|\\{\\d+,})\\??");

    // The engine finishes a lookaround before it goes on, so an alternation inside one keeps no stack frames.
    private static final Pattern LOOKAROUND = Pattern.compile("\\(\\?<?[=!]");

    /**
     * The repeated alternations of an expression that recurse, each as a message.
     *
     * @param regex the expression
     * @param flags the flags it is compiled with
     * @return the messages, in the order the groups open
     */
    static List<String> findings(String regex, int flags) {
        return RegexTree.branches(regex, flags, new ArrayList<>()).stream().flatMap(RegexRecursion::groups)
            .filter(group -> RECURSIVE.matcher(group.quantifier()).matches() && alternates(group))
            .map(group -> message(group.quantifier())).toList();
    }

    private static Stream<Item> groups(List<List<Item>> branches) {
        return branches.stream().flatMap(List::stream).filter(item -> !item.body().isEmpty())
            .flatMap(item -> Stream.concat(Stream.of(item), groups(item.body())));
    }

    private static boolean alternates(Item item) {
        boolean lookaround = LOOKAROUND.matcher(item.token().text()).matches();
        return !lookaround && (item.body().size() > 1
            || item.body().stream().flatMap(List::stream).anyMatch(RegexRecursion::alternates));
    }

    private static String message(String quantifier) {
        return "The alternation that " + quantifier + " repeats takes stack frames for each repetition, so a text of a"
            + " few thousand characters overflows the stack: write the possessive quantifier, which loops, where the"
            + " match never has to give a repetition back, or bound the repetition";
    }
}
