package eu.ciechanowiec.airness.governance.jq;

import eu.ciechanowiec.airness.governance.shell.ShellCommands;
import eu.ciechanowiec.airness.governance.shell.ShellWord;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * What a shell command hands to jq as its program.
 *
 * @param programs every word jq reads as its program or as a file, or that another command passes on to jq
 * @param file     the word that names the file jq reads its program from, empty when it reads none from one
 */
record JqCommand(List<ShellWord> programs, Optional<ShellWord> file) {

    private static final Pattern NAME = Pattern.compile("(?:.*/)?jq", Pattern.DOTALL);
    // The command or the container image of jq, as another command names it that runs it.
    private static final Pattern RUN = Pattern.compile("(?:.*/)?jq(?:[:@][^/]*)?", Pattern.DOTALL);
    private static final Pattern ASSIGNMENT = Pattern.compile("[A-Za-z_]\\w*\\+?=.*", Pattern.DOTALL);
    // The commands that run the one their arguments name. An argument of any other command is a word like any other.
    private static final Set<String> RUNNERS = Set.of(
        "command", "devcontainer", "docker", "doas", "env", "exec", "find", "kubectl", "nice", "nohup", "npx",
        "podman", "run", "ssh", "sudo", "time", "timeout", "toolchain.sh", "xargs"
    );
    // A shell runs the script the next word names, and only a script that runs other commands runs jq through it.
    private static final Set<String> SHELLS = Set.of("bash", "sh");
    // Its name follows, and then the first command of the function.
    private static final String FUNCTION = "function";
    private static final String LONG_OPTION = "--jq";
    private static final String SHORT_OPTION = "-q";
    private static final String GITHUB = "gh";
    // How many words belong to an option of jq that takes a value.
    private static final Map<String, Integer> VALUES = Map.of(
        "--arg", 2, "--argjson", 2, "--slurpfile", 2, "--rawfile", 2, "--indent", 1, "--library-path", 1, "-L", 1
    );
    private static final String END = "--";
    private static final Pattern POSITIONAL = Pattern.compile("--(?:json)?args");
    private static final Pattern OPTIONS = Pattern.compile("-.+", Pattern.DOTALL);
    private static final Pattern FROM_FILE = Pattern.compile("--from-file|-(?!L)[A-Za-z]*f[A-Za-z]*");

    /**
     * Reads a command.
     *
     * @param command the words of the command
     * @return what it hands to jq
     */
    static JqCommand of(List<ShellWord> command) {
        boolean function = command.stream().limit(1).anyMatch(word -> FUNCTION.equals(word.text()));
        List<ShellWord> words = command.stream().skip(function ? 2 : 0).dropWhile(word -> ahead(word.text())).toList();
        String name = words.stream().findFirst().map(ShellWord::text).orElse("");
        String base = name.substring(name.lastIndexOf('/') + 1);
        boolean own = NAME.matcher(name).matches();
        return own || RUNNERS.contains(base)
            ? called(words.stream().dropWhile(word -> !RUN.matcher(word.text()).matches()).skip(1).toList())
            : new JqCommand(passed(words, GITHUB.equals(base)), Optional.empty());
    }

    private static List<ShellWord> passed(List<ShellWord> words, boolean github) {
        Set<String> options = github ? Set.of(LONG_OPTION, SHORT_OPTION) : Set.of(LONG_OPTION);
        return IntStream.range(0, words.size()).mapToObj(index -> option(words, index, options))
            .flatMap(Optional::stream).toList();
    }

    // Whether a word stands ahead of the name of a command.
    private static boolean ahead(String word) {
        return ShellCommands.RESERVED.contains(word) || SHELLS.contains(word) || ASSIGNMENT.matcher(word).matches();
    }

    // Every word jq reads as its program or as a file is an operand, and so is every word after two hyphens. After
    // --args, only the first operand can be the program.
    private static JqCommand called(List<ShellWord> arguments) {
        List<ShellWord> read = new ArrayList<>();
        int next = 0;
        while (next < arguments.size() && !END.equals(arguments.get(next).text())) {
            ShellWord argument = arguments.get(next);
            read.add(argument);
            next += 1 + VALUES.getOrDefault(argument.text(), 0);
        }
        List<ShellWord> operands = Stream.concat(
            read.stream().filter(word -> !OPTIONS.matcher(word.text()).matches()), arguments.stream().skip(next + 1L)
        ).toList();
        return new JqCommand(
            operands.stream().limit(any(read, POSITIONAL) ? 1 : operands.size()).toList(),
            operands.stream().limit(any(read, FROM_FILE) ? 1 : 0).findFirst()
        );
    }

    private static boolean any(List<ShellWord> read, Pattern option) {
        return read.stream().anyMatch(word -> option.matcher(word.text()).matches());
    }

    // The program a command passes on through an option, as the next word or after an equals sign.
    private static Optional<ShellWord> option(List<ShellWord> words, int index, Set<String> options) {
        ShellWord word = words.get(index);
        Optional<ShellWord> next = Stream.of(word).filter(option -> options.contains(option.text()))
            .flatMap(_ -> words.stream().skip(index + 1L).limit(1)).findFirst();
        return next.or(
            () -> Optional.of(word).filter(joined -> joined.text().startsWith(LONG_OPTION + '='))
                .map(joined -> new ShellWord(joined.line(), joined.text().substring(LONG_OPTION.length() + 1)))
        );
    }
}
