package eu.ciechanowiec.airness.governance.container;

import eu.ciechanowiec.airness.governance.Located;
import eu.ciechanowiec.airness.governance.Quotes;
import eu.ciechanowiec.airness.governance.java.JavaCode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;

/**
 * Reads the container images the commands of a shell script pull: what {@code run}, {@code create} and {@code pull}
 * of docker, podman and nerdctl name. A script written into a workflow or a pipeline is read the same way, since its
 * commands stand in the file as a script would write them.
 *
 * <p>The image is the first word of the command that is neither an option nor the value of one. A variable the same
 * text assigns one value, and a variable written with a default, are resolved.
 *
 * <p>A reference is read only where it carries a tag or a digest and nothing in it is left to a variable, because a
 * script is as often handed the image it runs or builds it first, and a bare name says neither. An image the same
 * text builds under that tag is passed over, and so is a command that a comment or a
 * printed message only quotes.
 */
@UtilityClass
public final class ShellImages {

    // Blank space inside a command, a line that is carried on included.
    private static final String BLANK = "(?:[ \\t]|\\\\\\r?\\n)++";
    private static final String CLIENT = "(?<![\\w./-])(?:docker|podman|nerdctl)" + BLANK;
    private static final Pattern COMMAND = Pattern.compile(
        CLIENT + "(?:(?:container|image)" + BLANK + ")?(?<verb>run|create|pull)(?=[ \\t])"
    );
    private static final Pattern BUILD = Pattern.compile(
        CLIENT + "(?:(?:buildx|builder|image)" + BLANK + ")?build(?=[ \\t])"
    );
    // One word of a command: quoted parts, expansions and plain characters written together. Every repetition is
    // possessive, because the matcher would otherwise use a stack frame for each character of a long string.
    private static final Pattern WORD = Pattern.compile(
        "\\G(?:[ \\t]|\\\\\\r?\\n)*+(?<word>(?:\"(?:\\\\[\\s\\S]|[^\"\\\\])*+\"|'[^']*+'|\\$\\([^()]*+\\)"
            + "|\\$\\{[^}]*+}|\\\\.|[^\\s\"'\\\\;&|()<>])++)"
    );
    private static final Pattern ASSIGNMENT = Pattern.compile(
        "(?m)^[ \\t]*(?:(?:export|readonly|local)[ \\t]+)?(?<name>[A-Za-z_]\\w*)="
            + "(?<value>\"[^\"\\n]*\"|'[^'\\n]*'|[^\\s\"';&|]+)[ \\t]*(?:[;#].*)?$"
    );
    private static final Pattern VARIABLE = Pattern.compile(
        "\\$(?:\\{(?<braced>[A-Za-z_]\\w*)}|(?<bare>[A-Za-z_]\\w*))"
    );
    private static final Pattern TAGGED = Pattern.compile("(?:-t|--tag=)(?<value>.+)");
    private static final Set<String> TAG = Set.of("-t", "--tag");
    private static final Pattern REFERENCE = Pattern.compile(
        "[a-z0-9][a-z0-9._/-]*(?::[0-9]+/[a-z0-9._/-]+)?(?::\\w[\\w.-]*)?(?:@sha256:[0-9a-f]{64})?"
    );
    // What stands before a command that is only written about: a comment, a printed message, or an open quote.
    private static final Pattern MESSAGE = Pattern.compile("(?:^|\\s)#|\\b(?:echo|printf)\\b[^;&|]*$");
    private static final Pattern OPENED = Pattern.compile("[\"']$");
    private static final Pattern FLAGS = Pattern.compile(
        "-[ditqP]+|--(?:rm|detach|interactive|tty|init|privileged|read-only|publish-all|no-healthcheck"
            + "|oom-kill-disable|quiet|disable-content-trust|all-tags|replace|help)"
    );
    private static final Pattern VALUED = Pattern.compile("-[ditqP]*[A-Za-z]|--[a-z0-9-]+");
    private static final String OPTION = "-";
    private static final String PULL = "pull";
    private static final String UNRESOLVED = "$";
    private static final char NEWLINE = '\n';

    /**
     * Every image the commands of a text name.
     *
     * @param text a shell script, or a file that holds the lines of one
     * @return the images with the lines their commands start on, in file order
     */
    public static List<Located<CommandImage>> in(String text) {
        Map<String, String> variables = variables(text);
        Set<String> built = commands(BUILD, text).flatMap(command -> tags(words(text, command.end())))
            .map(tag -> resolved(tag, variables)).collect(Collectors.toUnmodifiableSet());
        return commands(COMMAND, text).flatMap(
            command -> named(words(text, command.end())).map(word -> resolved(word, variables))
                .filter(ShellImages::pinned).filter(image -> !built.contains(image))
                .map(image -> new CommandImage(image, PULL.equals(command.group("verb"))))
                .map(image -> new Located<>(JavaCode.lineOf(text, command.start()), image))
        ).toList();
    }

    private static Stream<MatchResult> commands(Pattern command, String text) {
        return command.matcher(text).results().filter(
            found -> !quoted(text.substring(text.lastIndexOf(NEWLINE, found.start()) + 1, found.start()))
        );
    }

    // The tags a build command gives its image, each written beside its option or after it.
    private static Stream<String> tags(List<String> words) {
        Stream<String> following = IntStream.range(1, words.size())
            .filter(index -> TAG.contains(words.get(index - 1))).mapToObj(words::get);
        return Stream.concat(
            following, words.stream().map(TAGGED::matcher).filter(Matcher::matches).map(word -> word.group("value"))
        );
    }

    // Whether the text before a command on its line makes it words rather than a command. A quote opened right
    // before it starts a script handed to a shell or written as a YAML string.
    private static boolean quoted(String before) {
        String outside = OPENED.matcher(before).replaceFirst("");
        return MESSAGE.matcher(before).find() || odd(outside, '"') || odd(outside, '\'');
    }

    private static boolean odd(String text, char quote) {
        return text.chars().filter(character -> character == quote).count() % 2 != 0;
    }

    private static List<String> words(String text, int from) {
        List<String> words = new ArrayList<>();
        Matcher word = WORD.matcher(text).region(from, text.length());
        while (word.find()) {
            words.add(word.group("word"));
        }
        return words;
    }

    // The first word that is no option and no value of one.
    private static Stream<String> named(List<String> words) {
        if (words.isEmpty() || !words.getFirst().startsWith(OPTION)) {
            return words.stream().limit(1);
        }
        return named(words.subList(Math.min(width(words.getFirst()), words.size()), words.size()));
    }

    // How many words an option takes, its value counted.
    private static int width(String option) {
        return FLAGS.matcher(option).matches() || !VALUED.matcher(option).matches() ? 1 : 2;
    }

    private static boolean pinned(String image) {
        return !image.contains(UNRESOLVED) && REFERENCE.matcher(image).matches() && versioned(image);
    }

    private static boolean versioned(String image) {
        ImageReference reference = ImageReference.parse(image);
        return reference.tag().or(reference::digest).isPresent();
    }

    private static String resolved(String word, Map<String, String> variables) {
        String written = VariableDefaults.applied(Quotes.stripped(word));
        return VARIABLE.matcher(written).replaceAll(
            variable -> Matcher.quoteReplacement(
                variables.getOrDefault(
                    variable.start("braced") < 0 ? variable.group("bare") : variable.group("braced"), variable.group()
                )
            )
        );
    }

    // The variables the text assigns one value. One assigned twice depends on what ran, so it is left unresolved.
    private static Map<String, String> variables(String text) {
        Map<String, String> assigned = new HashMap<>();
        Set<String> changing = new HashSet<>();
        ASSIGNMENT.matcher(text).results().forEach(
            match -> {
                String value = VariableDefaults.applied(Quotes.stripped(match.group("value")));
                String name = match.group("name");
                assigned.putIfAbsent(name, value);
                if (value.contains(UNRESOLVED) || !value.equals(assigned.get(name))) {
                    changing.add(name);
                }
            }
        );
        assigned.keySet().removeAll(changing);
        return Map.copyOf(assigned);
    }

    /**
     * An image a command names.
     *
     * @param reference the reference, with its variables resolved
     * @param pulled    whether the command asks a registry for it, rather than running what a build may have left
     */
    public record CommandImage(String reference, boolean pulled) {
    }
}
