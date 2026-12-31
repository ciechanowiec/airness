package eu.ciechanowiec.airness.maven.opentofu;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads the native syntax of OpenTofu into blocks. What OpenTofu could not parse is passed over, because its own
 * commands, which run beside this, refuse the file and say why.
 *
 * @param tokens the tokens not read yet
 */
record NativeSyntax(Deque<HclToken> tokens) {

    private static final String ASSIGNMENT = "=";
    private static final String OPENING = "{";
    private static final String CLOSING = "}";
    private static final String OPENINGS = "{[(";
    private static final String CLOSINGS = "}])";
    private static final String QUOTE = "\"";

    static Block read(String text) {
        return new NativeSyntax(new ArrayDeque<>(HclToken.of(text))).body("", List.of(), 1);
    }

    private Block body(String type, List<String> labels, int line) {
        Map<String, String> arguments = new HashMap<>();
        List<Block> blocks = new ArrayList<>();
        while (!this.tokens.isEmpty() && !this.next(CLOSING)) {
            HclToken token = this.tokens.remove();
            if (token.name()) {
                this.statement(token, arguments, blocks);
            }
        }
        this.tokens.poll();
        return new Block(type, labels, line, arguments, blocks);
    }

    // A name opens an argument when an equals sign follows it, and a block otherwise.
    private void statement(HclToken name, Map<String, String> arguments, List<Block> blocks) {
        if (this.next(ASSIGNMENT)) {
            this.tokens.remove();
            arguments.put(name.text(), this.expression());
        } else {
            blocks.add(this.block(name));
        }
    }

    private Block block(HclToken type) {
        List<String> labels = new ArrayList<>();
        while (!this.tokens.isEmpty() && (this.tokens.element().name() || this.tokens.element().quoted())) {
            labels.add(this.tokens.remove().text().replace(QUOTE, ""));
        }
        if (!this.next(OPENING)) {
            return new Block(type.text(), labels, type.line(), Map.of(), List.of());
        }
        this.tokens.remove();
        return this.body(type.text(), labels, type.line());
    }

    // An expression ends with its line, or with the block written on one line around it, unless a bracket is open.
    private String expression() {
        StringBuilder expression = new StringBuilder();
        int depth = 0;
        while (!this.tokens.isEmpty() && (depth > 0 || !this.ended())) {
            HclToken token = this.tokens.remove();
            depth += Boolean.compare(OPENINGS.contains(token.text()), CLOSINGS.contains(token.text()));
            append(expression, token);
        }
        return expression.toString();
    }

    private static void append(StringBuilder expression, HclToken token) {
        if (token.lineEnd()) {
            return;
        }
        boolean joined = !expression.isEmpty() && word(expression.charAt(expression.length() - 1))
            && word(token.text().charAt(0));
        expression.append(joined ? " " : "").append(token.text());
    }

    // A name may hold a dash, so a - b and a-b stay apart.
    private static boolean word(char character) {
        return Character.isLetterOrDigit(character) || character == '_' || character == '-';
    }

    private boolean ended() {
        return this.tokens.element().lineEnd() || this.next(CLOSING);
    }

    private boolean next(String expected) {
        return !this.tokens.isEmpty() && this.tokens.element().reads(expected);
    }
}
