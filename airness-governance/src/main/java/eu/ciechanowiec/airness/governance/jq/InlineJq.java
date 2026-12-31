package eu.ciechanowiec.airness.governance.jq;

import eu.ciechanowiec.airness.governance.Located;
import eu.ciechanowiec.airness.governance.shell.ShellCommands;
import eu.ciechanowiec.airness.governance.shell.ShellWord;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;

/**
 * Finds the jq programs of a shell script that belong in a jq module, where a test can reach them: a program that
 * spans lines, one that defines a function, and one jq reads from a file or a stream, because a
 * module holds no program of its own and nothing tests any other file.
 *
 * <p>A program is what a command named {@code jq} receives beside its options, whether that command stands alone or
 * another one runs it, and what follows the option {@code --jq} of another command, such as {@code gh}. A program that
 * is one variable is what the same script assigns to that variable. The value of a jq variable is no program, whatever
 * it holds, and a program another command prints is not known here.
 */
@UtilityClass
public final class InlineJq {

    private static final Pattern ASSIGNMENT = Pattern.compile(
        "(?<name>[A-Za-z_]\\w*)\\+?=(?<value>.*)", Pattern.DOTALL
    );
    private static final Pattern VARIABLE = Pattern.compile("\\$\\{(?<name>\\w+)}");

    /**
     * The programs of a script that belong in a module.
     *
     * @param script the script
     * @return why each does, at the line the program starts on
     */
    public static List<Located<String>> problems(String script) {
        List<List<ShellWord>> commands = ShellCommands.of(script);
        Map<String, List<ShellWord>> assigned = commands.stream().flatMap(List::stream)
            .map(word -> Map.entry(word.line(), ASSIGNMENT.matcher(word.text())))
            .filter(word -> word.getValue().matches())
            .collect(
                Collectors.groupingBy(
                    word -> word.getValue().group("name"),
                    Collectors.mapping(
                        word -> new ShellWord(word.getKey(), word.getValue().group("value")), Collectors.toList()
                    )
                )
            );
        return commands.stream().map(JqCommand::of).flatMap(command -> problems(command, assigned)).distinct()
            .sorted(Comparator.comparingInt(Located::line)).toList();
    }

    private static Stream<Located<String>> problems(JqCommand command, Map<String, List<ShellWord>> assigned) {
        return Stream.concat(
            command.file().stream()
                .map(file -> new Located<>(file.line(), "the jq program is read from a file no test covers")),
            command.programs().stream().flatMap(program -> held(program, assigned).stream())
                .flatMap(program -> problem(program).stream())
        );
    }

    // What a program holds: itself, or every value the script assigns to the variable it is.
    private static List<ShellWord> held(ShellWord program, Map<String, List<ShellWord>> assigned) {
        return Optional.of(VARIABLE.matcher(program.text())).filter(Matcher::matches)
            .map(variable -> assigned.getOrDefault(variable.group("name"), List.of()))
            .orElse(List.of(program));
    }

    private static Optional<Located<String>> problem(ShellWord program) {
        Optional<String> defines = Optional.of("the jq program defines a function")
            .filter(_ -> !JqFunctions.of(program.text()).isEmpty());
        return defines.or(() -> Optional.of("the jq program spans lines").filter(_ -> program.text().contains("\n")))
            .map(why -> new Located<>(program.line(), why));
    }
}
