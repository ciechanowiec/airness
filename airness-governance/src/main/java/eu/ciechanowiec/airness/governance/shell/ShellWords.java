package eu.ciechanowiec.airness.governance.shell;

import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.ObjIntConsumer;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;

/**
 * Reads the words of a shell script, taking away their quotation marks and handing the commands of a substitution to
 * the reader of commands.
 */
final class ShellWords {

    private static final Pattern BACKTICK = Pattern.compile("`");
    // Everything up to the next character that means something to the shell, in a word and between double quotes.
    private static final Pattern PLAIN = Pattern.compile("[^ \\t\\r\\n;&|()<>`$'\"\\\\]++");
    private static final Pattern QUOTED = Pattern.compile("[^`$\"\\\\]++");
    private static final Pattern EXPANDED = Pattern.compile("[^`$}'\"\\\\]++");
    private static final Pattern VARIABLE = Pattern.compile("\\$(?:(?<bare>\\w++)|\\{(?<braced>\\w++)})");
    private static final Pattern SINGLE = Pattern.compile("'(?<text>[^']*+)'?");
    private static final Pattern ANSI = Pattern.compile("\\$'(?<text>(?:[^'\\\\]++|\\\\.)*+)'?", Pattern.DOTALL);
    private static final Pattern ESCAPE = Pattern.compile("\\\\(?<text>.?)", Pattern.DOTALL);
    private static final Pattern QUOTE = Pattern.compile("\"");
    private static final Pattern CALCULATION = Pattern.compile("\\$" + ShellCommands.ARITHMETIC.pattern());
    private static final Pattern COMMAND = Pattern.compile("\\$\\(");
    private static final Pattern PROCESS = Pattern.compile("[<>]\\(");
    private static final Pattern PARAMETER = Pattern.compile("\\$\\{");
    private static final Pattern BRACE = Pattern.compile("}");
    private static final Pattern DOLLAR = Pattern.compile("\\$");
    // What a backslash escapes between double quotes. Ahead of anything else it stands for itself.
    private static final Set<String> ESCAPABLE = Set.of("$", "`", "\"", "\\", "\n");
    private static final String TEXT = "text";
    private static final String NEWLINE = "\n";

    private final ShellCursor cursor;
    private final Consumer<Pattern> commands;
    private final ObjIntConsumer<String> expressions;

    /**
     * A reader of the words at a cursor.
     *
     * @param cursor      the place in the script
     * @param commands    reads the commands at the cursor up to what closes them, and that as well
     * @param expressions reads the substitutions of an arithmetic expression, given with the line it starts on
     */
    ShellWords(ShellCursor cursor, Consumer<Pattern> commands, ObjIntConsumer<String> expressions) {
        this.cursor = cursor;
        this.commands = commands;
        this.expressions = expressions;
    }

    /**
     * Reads the word that starts here.
     *
     * @return the word
     */
    ShellWord word() {
        int line = this.cursor.line();
        StringBuilder text = new StringBuilder();
        boolean inside = true;
        while (inside) {
            inside = this.plain(PLAIN, text) || this.quoted(text) || this.expansion(text) || this.process(text);
        }
        return new ShellWord(line, text.toString());
    }

    private boolean plain(Pattern pattern, StringBuilder text) {
        Optional<MatchResult> read = this.cursor.read(pattern);
        read.ifPresent(plain -> text.append(plain.group()));
        return read.isPresent();
    }

    private boolean quoted(StringBuilder text) {
        Optional<String> literal = this.cursor.read(SINGLE).map(single -> single.group(TEXT))
            .or(() -> this.cursor.read(ANSI).map(ansi -> ansi.group(TEXT).replace("\\n", NEWLINE)))
            .or(() -> this.cursor.read(ESCAPE).map(escape -> escape.group(TEXT).replace(NEWLINE, "")));
        literal.ifPresent(text::append);
        boolean quote = literal.isEmpty() && this.cursor.skips(QUOTE);
        if (quote) {
            this.expanded(QUOTE, QUOTED, text);
        }
        return quote || literal.isPresent();
    }

    /**
     * Reads text in which only substitutions and backslashes mean something. A line a backslash carries on stays a
     * line of its own here, because the word is written over both.
     *
     * @param closing  what ends the text, which is read as well
     * @param ordinary what means nothing in the text
     * @param text     receives what the text holds
     */
    void expanded(Pattern closing, Pattern ordinary, StringBuilder text) {
        while (this.inside(closing)) {
            if (!this.plain(ordinary, text) && !this.expansion(text)) {
                this.cursor.read(ESCAPE).map(escape -> escape.group(TEXT)).map(ShellWords::unescaped)
                    .ifPresent(text::append);
            }
        }
        this.cursor.skips(closing);
    }

    private static String unescaped(String escaped) {
        return ESCAPABLE.contains(escaped) ? escaped : '\\' + escaped;
    }

    private boolean inside(Pattern closing) {
        return this.cursor.more() && !this.cursor.at(closing);
    }

    private boolean expansion(StringBuilder text) {
        int line = this.cursor.line();
        Optional<String> placeholder = this.cursor.read(CALCULATION).map(read -> this.calculated(read, line))
            .or(() -> this.cursor.read(COMMAND).map(_ -> this.substituted(ShellCommands.CLOSED)))
            .or(() -> this.cursor.read(BACKTICK).map(_ -> this.substituted(BACKTICK)))
            .or(() -> this.cursor.read(VARIABLE).map(ShellWords::variable))
            .or(() -> this.cursor.read(PARAMETER).map(_ -> this.parameter()))
            .or(() -> this.cursor.read(DOLLAR).map(MatchResult::group));
        placeholder.ifPresent(text::append);
        return placeholder.isPresent();
    }

    private String substituted(Pattern closing) {
        this.commands.accept(closing);
        return "$()";
    }

    private String calculated(MatchResult expression, int line) {
        this.expressions.accept(expression.group(TEXT), line);
        return "0";
    }

    private static String variable(MatchResult read) {
        return "${" + Optional.ofNullable(read.group("bare")).orElseGet(() -> read.group("braced")) + '}';
    }

    private String parameter() {
        StringBuilder text = new StringBuilder();
        while (this.inside(BRACE)) {
            if (!this.plain(EXPANDED, text) && !this.quoted(text)) {
                this.expansion(text);
            }
        }
        this.cursor.skips(BRACE);
        return "${}";
    }

    private boolean process(StringBuilder text) {
        boolean process = this.cursor.skips(PROCESS);
        if (process) {
            this.commands.accept(ShellCommands.CLOSED);
            text.append("<()");
        }
        return process;
    }
}
