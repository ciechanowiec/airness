package eu.ciechanowiec.airness.governance.template;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import lombok.experimental.UtilityClass;

/**
 * What a fragment is called and how many arguments it takes, read from the way one is written.
 *
 * <p>A fragment is written the same whether it is being declared or being called, so the declaration
 * {@code field(control, value, error)} and the call {@code field(${name}, '', '')} are one shape read
 * twice. Reading it in one place is what lets the rule over declarations and the rule over calls agree
 * about what a name is and where an argument list ends. Two readings would eventually disagree on a
 * fragment whose argument holds a comma, and then one rule would report on something the other had
 * already accepted.
 *
 * <p>Nothing here decides anything. It says only what was written, so that a caller can ask whether
 * what was written is answered somewhere else.
 */
@UtilityClass
final class FragmentSignature {

    private static final char OPENS = '(';

    private static final char CLOSES = ')';

    private static final char SEPARATOR = ',';

    // A literal, under either quotation or as a substitution the engine composes. What sits inside one
    // is a value rather than a list, so a comma there separates nothing.
    //
    // The third form is the one a template reaches for whenever a value has to read as a sentence, and
    // a sentence is exactly where a comma turns up. Reading it as a separator splits one argument into
    // two and reports a call that hands over the number the declaration asks for.
    //
    // A doubled quote inside a literal is read as the end of one literal and the start of the next.
    private static final Pattern QUOTED = Pattern.compile(
        "'(?:\\\\.|[^'\\\\])*+'(?:'(?:\\\\.|[^'\\\\])*+')*+"
            + "|\"(?:\\\\.|[^\"\\\\])*+\"(?:\"(?:\\\\.|[^\"\\\\])*+\")*+"
            + "|\\|[^|]*\\|"
    );

    // A group holding no further group. Taking every one of those out and asking again reduces a
    // nesting of any depth, which is what keeps this file from counting brackets itself.
    private static final Pattern INNERMOST = Pattern.compile("[(\\[{][^()\\[\\]{}]*[)\\]}]");

    private static final Pattern ESCAPED = Pattern.compile("\\\\([\\\\'])");

    private static final Pattern LITERAL_NAME = Pattern.compile("[\\w.\\[\\]:/-]+");

    private static final Pattern LABEL_LITERAL = Pattern.compile("'(?:\\\\.|[^'\\\\])*+'");

    /**
     * How many arguments a fragment takes.
     *
     * <p>Commas inside a nested call or inside a quoted literal separate nothing, so a fragment
     * written as {@code field('one, two', other)} takes two arguments rather than three.
     *
     * @param written a fragment as it was declared or called, such as {@code field(label, name)}
     * @return the number of arguments, and zero for one that writes no list at all
     */
    static int arguments(String written) {
        int opens = written.indexOf(OPENS);
        int closes = written.lastIndexOf(CLOSES);
        if (opens < 0 || closes < opens) {
            return 0;
        }
        String list = written.substring(opens + 1, closes).trim();
        return list.isEmpty() ? 0 : separators(list) + 1;
    }

    static FragmentArguments supplied(String written) {
        int opens = written.indexOf(OPENS);
        int closes = written.lastIndexOf(CLOSES);
        if (opens < 0 || closes < opens) {
            return new FragmentArguments(0, List.of());
        }
        String list = written.substring(opens + 1, closes);
        return new FragmentArguments(arguments(written), labels(list));
    }

    private static List<FragmentArguments.Label> labels(String list) {
        String masked = flattened(QUOTED.matcher(list).replaceAll(literal -> " ".repeat(literal.group().length())));
        List<FragmentArguments.Label> names = new ArrayList<>();
        int from = 0;
        for (String argument : masked.split(",", -1)) {
            names.add(label(list.substring(from, from + argument.length()), argument));
            from += argument.length() + 1;
        }
        return List.copyOf(names);
    }

    private static FragmentArguments.Label label(String original, String masked) {
        int equals = masked.indexOf('=');
        if (equals < 0 || comparison(masked, equals)) {
            return new FragmentArguments.Label(false, Optional.empty());
        }
        String name = original.substring(0, equals).trim();
        return new FragmentArguments.Label(true, literalName(name));
    }

    private static Optional<String> literalName(String name) {
        if (LABEL_LITERAL.matcher(name).matches()) {
            return Optional.of(ESCAPED.matcher(name.substring(1, name.length() - 1)).replaceAll("$1"));
        }
        return Optional.of(name).filter(value -> LITERAL_NAME.matcher(value).matches());
    }

    private static boolean comparison(String masked, int equals) {
        boolean prefixed = equals > 0 && "!<>".indexOf(masked.charAt(equals - 1)) >= 0;
        return masked.startsWith("==", equals) || prefixed;
    }

    /**
     * Whether the fragment writes an explicit, closed argument list.
     *
     * @param written a fragment as it was declared or called
     * @return whether an argument list is written, including an empty one
     */
    static boolean listsArguments(String written) {
        int opens = written.indexOf(OPENS);
        int closes = written.lastIndexOf(CLOSES);
        return opens >= 0 && closes > opens;
    }

    /**
     * The name a fragment is known by, which is everything before its argument list.
     *
     * @param written a fragment as it was declared or called
     * @return the fragment name
     */
    static String name(String written) {
        int opens = written.indexOf(OPENS);
        return (opens < 0 ? written : written.substring(0, opens)).trim();
    }

    /**
     * The names a fragment declares its arguments under, in the order it declares them.
     *
     * <p>A declaration writes plain names where a call writes values, so this reads a declaration and
     * would make nothing of a call. What it answers is what the fragment binds for whoever draws it,
     * which is what lets a rule about where a name is bound tell a parameter apart from a name reached
     * from somewhere above.
     *
     * @param written a fragment as it was declared, such as {@code field(label, name)}
     * @return the argument names, and none for a fragment that writes no list at all
     */
    static List<String> names(String written) {
        int opens = written.indexOf(OPENS);
        int closes = written.lastIndexOf(CLOSES);
        boolean listed = opens >= 0 && closes > opens;
        return listed ? declared(written.substring(opens + 1, closes)) : List.of();
    }

    private static List<String> declared(String list) {
        return Arrays.stream(list.split(String.valueOf(SEPARATOR)))
            .map(String::trim)
            .filter(name -> !name.isEmpty())
            .toList();
    }

    // What is left once every literal and every group has been taken out is the list itself, so the
    // commas still standing are the ones that separate one argument from the next.
    private static int separators(String list) {
        return Math.toIntExact(
            flattened(QUOTED.matcher(list).replaceAll(""))
                .chars()
                .filter(character -> character == SEPARATOR)
                .count()
        );
    }

    private static String flattened(String list) {
        String reduced = INNERMOST.matcher(list).replaceAll(group -> " ".repeat(group.group().length()));
        return reduced.equals(list) ? list : flattened(reduced);
    }
}
