package eu.ciechanowiec.airness.maven.opentofu;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * One token of a file in the native syntax of OpenTofu, with the line it starts on. A quoted text and a heredoc are one
 * token each, whatever they interpolate, so a brace or a name inside one is never read as part of the configuration.
 *
 * @param text what the token reads
 * @param line the line it starts on, from 1
 */
record HclToken(String text, int line) {

    private static final String NAME_CHARACTERS = "[\\p{L}_][\\p{L}\\p{N}_-]*+";
    private static final Pattern HEREDOC = Pattern.compile("<<-?(" + NAME_CHARACTERS + ")[ \\t\\r]*\\n");
    private static final Pattern PLAIN = Pattern.compile(
        "[ \\t\\r\\uFEFF]++|#[^\\n]*+|//[^\\n]*+|(?s:/\\*.*?(?:\\*/|\\z))|" + NAME_CHARACTERS + "|(?s:.)"
    );
    private static final Pattern NAME = Pattern.compile(NAME_CHARACTERS);
    private static final Pattern PASSED_OVER = Pattern.compile("[ \\t\\r\\uFEFF]+|(?s:#.*|//.*|/\\*.*)");
    private static final String NEWLINE = "\n";
    private static final char LINE_END = '\n';
    private static final char QUOTE = '"';
    // A template opens with ${ or %{, which a doubled first character takes back.
    private static final Pattern TEMPLATE = Pattern.compile("[$%]\\{");
    private static final Pattern QUOTED_PART = Pattern.compile("(?s)\\\\.|\\$\\$\\{|%%\\{|.");
    private static final int TEMPLATE_START = 2;

    /**
     * Reads the tokens of a file, without its blank space and comments. A text that ends too early ends the last
     * token, because OpenTofu itself refuses a file it cannot parse.
     *
     * @param text the text of the file
     * @return the tokens, line ends included
     */
    static List<HclToken> of(String text) {
        List<HclToken> tokens = new ArrayList<>();
        int line = 1;
        int start = 0;
        while (start < text.length()) {
            int end = end(text, start);
            String part = text.substring(start, end);
            if (!PASSED_OVER.matcher(part).matches()) {
                tokens.add(new HclToken(part, line));
            }
            line += Math.toIntExact(part.chars().filter(character -> character == LINE_END).count());
            start = end;
        }
        return List.copyOf(tokens);
    }

    boolean reads(String expected) {
        return expected.equals(this.text);
    }

    boolean lineEnd() {
        return NEWLINE.equals(this.text);
    }

    boolean name() {
        return NAME.matcher(this.text).matches();
    }

    boolean quoted() {
        return this.text.charAt(0) == QUOTE;
    }

    private static int end(String text, int start) {
        if (text.charAt(start) == QUOTE) {
            return quotationEnd(text, start);
        }
        Matcher heredoc = HEREDOC.matcher(text).region(start, text.length());
        return heredoc.lookingAt() ? terminated(text, heredoc.end(), heredoc.group(1)) : plainEnd(text, start);
    }

    private static int plainEnd(String text, int start) {
        Matcher plain = PLAIN.matcher(text).region(start, text.length());
        return plain.lookingAt() ? plain.end() : text.length();
    }

    // The line end after the closing name stays a token of its own, which ends the argument the heredoc is.
    private static int terminated(String text, int start, String name) {
        Matcher closing = Pattern.compile("(?m)^[ \\t]*+" + Pattern.quote(name) + "(?=[ \\t\\r]*+$)").matcher(text);
        return closing.find(start) ? closing.end() : text.length();
    }

    private static int quotationEnd(String text, int start) {
        int index = start + 1;
        while (index < text.length() && text.charAt(index) != QUOTE) {
            index = past(text, index);
        }
        return Math.min(index + 1, text.length());
    }

    private static int past(String text, int index) {
        if (TEMPLATE.matcher(text).region(index, text.length()).lookingAt()) {
            return interpolated(text, index + TEMPLATE_START);
        }
        Matcher part = QUOTED_PART.matcher(text).region(index, text.length());
        return part.lookingAt() ? part.end() : text.length();
    }

    // An expression inside a quoted text holds braces and quoted texts of its own.
    private static int interpolated(String text, int start) {
        int depth = 1;
        int index = start;
        while (index < text.length() && depth > 0) {
            char character = text.charAt(index);
            depth += Boolean.compare(character == '{', character == '}');
            index = character == QUOTE ? quotationEnd(text, index) : index + 1;
        }
        return index;
    }
}
