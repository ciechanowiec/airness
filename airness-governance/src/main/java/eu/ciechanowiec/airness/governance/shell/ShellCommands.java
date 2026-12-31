package eu.ciechanowiec.airness.governance.shell;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;

/**
 * Reads the commands of a shell script, those inside a substitution, a subshell and a here-document among them.
 *
 * <p>Only what decides where a command and each of its words start and end is read: quotation marks, substitutions,
 * redirections, here-documents, comments and the patterns of a {@code case}. A redirection and its target are no words
 * of the command. A script that does not parse is read as far as its text goes.
 */
public final class ShellCommands {

    /**
     * The words that stand ahead of the name of a command and belong to the shell.
     */
    public static final Set<String> RESERVED = Set.of("!", "{", "do", "elif", "else", "if", "then", "until", "while");
    /**
     * What closes a subshell and a substitution.
     */
    static final Pattern CLOSED = Pattern.compile("\\)");
    /**
     * An arithmetic expression in its own brackets, in which others nest as deep as one ever goes.
     */
    static final Pattern ARITHMETIC = Pattern.compile(
        "\\(\\((?<text>(?:[^()]++|\\((?:[^()]++|\\((?:[^()]++|\\([^()]*+\\))*+\\))*+\\))*+)\\)\\)"
    );

    private static final Pattern BLANK = Pattern.compile("(?:[ \\t\\r]|\\\\\\r?\\n)++");
    // Blank space, or a comment, which starts where a word could.
    private static final Pattern IGNORED = Pattern.compile(BLANK.pattern() + "|#[^\\n]*+");
    private static final Pattern HEREDOC = Pattern.compile("\\d*+<<(?<tabs>-?)(?!<)");
    private static final Pattern REDIRECTION = Pattern.compile("\\d*+(?:<<<|&>>?|>>|<>|>\\||[<>]&|[<>](?!\\())");
    private static final Pattern SEPARATOR = Pattern.compile("[;&|)\\n]");
    private static final Pattern SUBSHELL = Pattern.compile("\\(");
    private static final Pattern NEVER = Pattern.compile("(?!)");
    // A quotation mark anywhere in the delimiter of a here-document leaves its body as it is written.
    private static final Pattern LITERAL = Pattern.compile("[^\\s;&|()<>'\"\\\\]*+['\"\\\\]");
    private static final Pattern EXPANDED_BODY = Pattern.compile("[^`$\\\\]++");
    private static final String CASE = "case";
    private static final String CASE_END = "esac";
    private static final String TEXT = "text";
    private static final String NEWLINE = "\n";

    private final ShellCursor cursor;
    private final ShellWords reader;
    private final List<List<ShellWord>> commands;
    private final Deque<Heredoc> heredocs;

    private ShellCommands(String script, int first, List<List<ShellWord>> commands) {
        this.cursor = new ShellCursor(script, first);
        this.reader = new ShellWords(this.cursor, this::read, this::expanded);
        this.commands = commands;
        this.heredocs = new ArrayDeque<>();
    }

    /**
     * Every command of a script, as the words it is made of.
     *
     * @param script the script
     * @return the commands that hold a word, a command inside another ahead of the one that holds it
     */
    public static List<List<ShellWord>> of(String script) {
        List<List<ShellWord>> commands = new ArrayList<>();
        new ShellCommands(script, 1, commands).read(NEVER);
        return List.copyOf(commands);
    }

    // Reads commands up to what closes them. The bracket after a pattern of a case closes nothing.
    private void read(Pattern closing) {
        List<ShellWord> words = new ArrayList<>();
        Deque<String> cases = new ArrayDeque<>();
        while (this.inside(closing, cases)) {
            if (!this.passed()) {
                this.step(words, cases);
            }
        }
        this.end(words);
        this.cursor.skips(closing);
    }

    private boolean inside(Pattern closing, Deque<String> cases) {
        return this.cursor.more() && !(cases.isEmpty() && this.cursor.at(closing));
    }

    // What stands between the words of a command and is none of them.
    private boolean passed() {
        return this.cursor.skips(IGNORED) || this.arithmetic() || this.heredoc() || this.redirection();
    }

    private boolean arithmetic() {
        int line = this.cursor.line();
        Optional<String> expression = this.cursor.read(ARITHMETIC).map(read -> read.group(TEXT));
        expression.ifPresent(text -> this.expanded(text, line));
        return expression.isPresent();
    }

    // Reads the commands of the substitutions in a text that holds no other command, which starts on the line.
    private void expanded(String text, int line) {
        new ShellCommands(text, line, this.commands).reader.expanded(NEVER, EXPANDED_BODY, new StringBuilder());
    }

    private void step(List<ShellWord> words, Deque<String> cases) {
        if (!this.separated(words) && !this.subshell(words)) {
            ShellWord word = this.reader.word();
            Optional.of(word.text())
                .filter(_ -> words.stream().map(ShellWord::text).allMatch(RESERVED::contains))
                .ifPresent(first -> counted(first, cases));
            words.add(word);
        }
    }

    private static void counted(String first, Deque<String> cases) {
        if (CASE.equals(first)) {
            cases.push(first);
        } else if (CASE_END.equals(first)) {
            cases.poll();
        }
    }

    private boolean separated(List<ShellWord> words) {
        Optional<String> separator = this.cursor.read(SEPARATOR).map(MatchResult::group);
        separator.ifPresent(_ -> this.end(words));
        separator.filter(NEWLINE::equals).ifPresent(_ -> this.bodies());
        return separator.isPresent();
    }

    private boolean subshell(List<ShellWord> words) {
        boolean opened = this.cursor.skips(SUBSHELL);
        if (opened) {
            this.end(words);
            this.read(CLOSED);
        }
        return opened;
    }

    private void end(List<ShellWord> words) {
        if (!words.isEmpty()) {
            this.commands.add(List.copyOf(words));
            words.clear();
        }
    }

    private boolean redirection() {
        boolean redirected = this.cursor.skips(REDIRECTION);
        if (redirected) {
            this.cursor.skips(BLANK);
            this.reader.word();
        }
        return redirected;
    }

    private boolean heredoc() {
        Optional<MatchResult> operator = this.cursor.read(HEREDOC);
        operator.ifPresent(
            opened -> {
                this.cursor.skips(BLANK);
                boolean literal = this.cursor.at(LITERAL);
                this.heredocs.add(new Heredoc(this.reader.word().text(), !opened.group("tabs").isEmpty(), literal));
            }
        );
        return operator.isPresent();
    }

    // Reads the here-documents whose bodies start on this line, in the order they were opened.
    private void bodies() {
        List<Heredoc> opened = List.copyOf(this.heredocs);
        this.heredocs.clear();
        opened.forEach(this::body);
    }

    private void body(Heredoc heredoc) {
        int line = this.cursor.line();
        String body = this.cursor.read(heredoc.body()).map(read -> read.group(TEXT)).orElse("");
        if (!heredoc.literal()) {
            this.expanded(body, line);
        }
    }

    /**
     * A here-document whose body has not been read yet.
     *
     * @param delimiter the line that ends it
     * @param tabs      whether tabs may stand ahead of the delimiter
     * @param literal   whether the shell expands nothing in its body
     */
    private record Heredoc(String delimiter, boolean tabs, boolean literal) {

        private Pattern body() {
            String end = (this.tabs ? "\\t*+" : "") + Pattern.quote(this.delimiter) + "\\r?(?:\\n|\\z)";
            return Pattern.compile("(?<text>(?:(?!" + end + ")[^\\n]*+\\n)*+)(?:" + end + ")?");
        }
    }
}
