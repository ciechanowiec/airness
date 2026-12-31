package eu.ciechanowiec.airness.governance.shell;

/**
 * A word of a shell command, as the command receives it.
 *
 * @param line the one-based line of the script it starts on
 * @param text what it holds, without its quotation marks, where a command substitution stands as {@code $()} and a
 *             process substitution as {@code <()}, a variable stands as {@code ${name}}, and
 *             any other parameter expansion as {@code ${}}
 */
public record ShellWord(int line, String text) {
}
