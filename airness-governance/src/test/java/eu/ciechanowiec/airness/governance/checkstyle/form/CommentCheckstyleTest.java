package eu.ciechanowiec.airness.governance.checkstyle.form;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.governance.checkstyle.CheckstyleRule;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The comments under test are written inside string literals, which Checkstyle does not read as comments, so this
 * file passes the rules it tests. Each address is assembled from two literals, so that no line of this file holds
 * one a link checker would follow.
 */
class CommentCheckstyleTest {

    private static final String INHERIT = "AirnessInheritDocAddsSomething";
    private static final String ADDRESS = "AirnessJavadocAddressIsALink";
    private static final String CODE = "AirnessCodeIsNotCommentedOut";
    private static final String JAVADOC = "/*" + "*\n";
    private static final String SITE = "https" + "://example.com";
    private static final String END = "\n */\n";
    private static final int LONG = 20_000;
    private static final String SAMPLE = """
        class Sample {
            private int count;

            Sample(int count) {
                this.count = count;
            }

            @Override
            public String toString() {
                return String.valueOf(this.count);
            }
        }
        """;

    @Test
    void reportsAnInheritTagAloneOrWithNothingToInherit(@TempDir Path directory) {
        String alone = JAVADOC + " * {@inheritDoc}" + END;
        String withText = JAVADOC + " * {@inheritDoc} It also counts." + END;
        List<String> sources = List.of(
            SAMPLE.replace("    @Override", indented(alone) + "    @Override"),
            SAMPLE.replace("    private int count;", indented(withText) + "    private int count;"),
            SAMPLE.replace("    Sample(int count)", indented(withText) + "    Sample(int count)"),
            withText + SAMPLE
        );
        assertEquals(
            List.of(), sources.stream().filter(source -> CheckstyleRule.findings(directory, source, INHERIT) != 1)
                .toList(),
            "each idle inheritDoc is reported"
        );
    }

    @Test
    void readsACommentOfAnyLengthForItsAddresses(@TempDir Path directory) {
        String text = JAVADOC + " * It counts.\n".repeat(LONG);
        assertEquals(
            0, CheckstyleRule.findings(directory, text + END + SAMPLE, ADDRESS), "no long comment ends the reading"
        );
        assertEquals(
            1, CheckstyleRule.findings(directory, text + " * See " + SITE + END + SAMPLE, ADDRESS),
            "an address at its end is reported"
        );
    }

    @Test
    void leavesAnInheritTagThatAddsToAnOverrideAlone(@TempDir Path directory) {
        String withText = JAVADOC + " * {@inheritDoc}\n *\n * <p>It also counts." + END;
        String other = JAVADOC + " * Counts." + END;
        List<String> sources = List.of(
            SAMPLE.replace("    @Override", indented(withText) + "    @Override"),
            SAMPLE.replace("    @Override", indented(other) + "    @Override"), SAMPLE
        );
        assertEquals(
            List.of(), sources.stream().filter(source -> CheckstyleRule.findings(directory, source, INHERIT) != 0)
                .toList(),
            "no inheritDoc that adds something is reported"
        );
    }

    @Test
    void reportsABareAddressInJavadoc(@TempDir Path directory) {
        List<String> comments = List.of(
            JAVADOC + " * See " + SITE + " for more." + END,
            JAVADOC + " * Counts.\n *\n * <p>Read http" + "://example.com first." + END
        );
        assertEquals(
            List.of(), comments.stream().filter(comment -> documented(directory, ADDRESS, comment) != 1).toList(),
            "each bare address is reported"
        );
    }

    @Test
    void leavesAMarkedUpOrCodeAddressAndOtherCommentsAlone(@TempDir Path directory) {
        List<String> comments = List.of(
            JAVADOC + " * See <a href=\"" + SITE + "\">the guide</a>." + END,
            JAVADOC + " * See <a href=\"" + SITE + "\">" + SITE + "</a>." + END,
            JAVADOC + " * Counts.\n *\n * @see <a href=\"" + SITE + "\">the guide</a>" + END,
            JAVADOC + " * Reads {@code " + SITE + "} as text." + END,
            "// See " + SITE + " for more.\n", "/* See " + SITE + " for more. */\n"
        );
        assertEquals(
            List.of(), comments.stream().filter(comment -> documented(directory, ADDRESS, comment) != 0).toList(),
            "no other address is reported"
        );
    }

    @Test
    void reportsCodeTakenOutOfTheBuildInEveryCommentForm(@TempDir Path directory) {
        List<String> comments = List.of(
            "// this.count++;\n", "// if (this.count > 1) {\n", "//     }\n", "/* this.count++; */\n",
            "/*\n * this.count = 2;\n */\n"
        );
        assertEquals(
            List.of(), comments.stream().filter(comment -> documented(directory, CODE, comment) != 1).toList(),
            "each commented-out statement is reported"
        );
    }

    @Test
    void leavesProseAndJavadocSamplesAlone(@TempDir Path directory) {
        List<String> comments = List.of(
            "// Counts the calls.\n", "// See {@link Sample}\n", "/* Counts the calls, then stops. */\n",
            JAVADOC + " * Counts, as in {@code this.count++;}\n * <pre>\n * this.count++;\n * </pre>" + END
        );
        assertEquals(
            List.of(), comments.stream().filter(comment -> documented(directory, CODE, comment) != 0).toList(),
            "no prose or sample is reported"
        );
    }

    private static int documented(Path directory, String rule, String comment) {
        String source = SAMPLE.replace("    private int count;", indented(comment) + "    private int count;");
        return CheckstyleRule.findings(directory, source, rule);
    }

    private static String indented(String comment) {
        return comment.lines().map(line -> "    " + line + "\n").reduce("", String::concat);
    }
}
