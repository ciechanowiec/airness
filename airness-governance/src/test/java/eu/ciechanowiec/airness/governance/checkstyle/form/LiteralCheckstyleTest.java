package eu.ciechanowiec.airness.governance.checkstyle.form;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The literal rules read the raw text of a literal token, so each escape a sample needs is written here behind an
 * escaped backslash, which leaves this file's own literals outside the rules it tests.
 */
class LiteralCheckstyleTest {

    private static final String FLOATING = "AirnessFloatingLiteralIsWhole";
    private static final String GROUPS = "AirnessLiteralUnderscoresGroupThousands";
    private static final String ESCAPE = "AirnessStringEscapeIsNeeded";
    private static final String SPACE = "AirnessSpaceIsWrittenAsASpace";
    private static final String OPENING = "\"\"\"\n        ";
    private static final String CLOSING = "\n        \"\"\"";
    private static final int LONG = 20_000;

    @Test
    void reportsAFloatingLiteralWithoutDigitsOnBothSidesOfItsPoint(@TempDir Path directory) {
        List<String> literals = List.of("1.", ".5", "1e3", "2F", "3D", "1.e3", ".5F", "0x1p3", "1.D");
        assertEquals(
            List.of(), FormCases.unreported(directory, FLOATING, sources(literals)), "each partial literal is reported"
        );
    }

    @Test
    void leavesAWholeFloatingLiteralAlone(@TempDir Path directory) {
        List<String> literals = List.of("1.0", "0.5", "1.0e3", "2.0F", "3.0D", "1_000.000_1", "0x1.8p1", "1", "1L");
        assertEquals(
            List.of(), FormCases.reported(directory, FLOATING, sources(literals)), "no whole literal is reported"
        );
    }

    @Test
    void reportsUnderscoresThatDoNotGroupThousands(@TempDir Path directory) {
        List<String> literals = List.of("1_00_000", "10_00", "1_000_0L", "1_0.5", "1.0001_5", "12_34.5F");
        assertEquals(
            List.of(), FormCases.unreported(directory, GROUPS, sources(literals)), "each odd grouping is reported"
        );
    }

    @Test
    void leavesThousandsHexadecimalAndDeliberateSeparatorsAlone(@TempDir Path directory) {
        List<String> literals = List.of(
            "1_000_000", "100_000L", "1_000.5", "1.000_5", "1.00051", "0xFF_FF", "0b1010_1010", "1__000", "12345"
        );
        assertEquals(
            List.of(), FormCases.reported(directory, GROUPS, sources(literals)), "no regular grouping is reported"
        );
    }

    @Test
    void reportsAnEscapeTheLiteralDoesNotNeed(@TempDir Path directory) {
        List<String> literals = List.of(
            "\"it\\'s\"", OPENING + "it\\'s" + CLOSING, OPENING + "say \\\"hi\\\" now" + CLOSING
        );
        assertEquals(
            List.of(), FormCases.unreported(directory, ESCAPE, sources(literals)), "each needless escape is reported"
        );
    }

    @Test
    void leavesAnEscapeTheLiteralNeedsAlone(@TempDir Path directory) {
        List<String> literals = List.of(
            "\"say \\\"hi\\\"\"", "'\\''", "\"\\\\'\"", OPENING + "a \\\"\"\" b" + CLOSING,
            OPENING + "a \"\\\"\" b" + CLOSING, OPENING + "it's \"fine\"" + CLOSING
        );
        assertEquals(
            List.of(), FormCases.reported(directory, ESCAPE, sources(literals)), "no needed escape is reported"
        );
    }

    @Test
    void readsALiteralOfAnyLengthForItsEscapes(@TempDir Path directory) {
        String text = "a\\t".repeat(LONG);
        List<String> needed = List.of("\"" + text + "\"", OPENING + text + CLOSING);
        List<String> needless = List.of("\"" + text + "\\'\"", OPENING + text + "\\'" + CLOSING);
        assertEquals(
            List.of(), FormCases.reported(directory, ESCAPE, sources(needed)), "no long literal ends the reading"
        );
        assertEquals(
            List.of(), FormCases.unreported(directory, ESCAPE, sources(needless)), "an escape at its end is reported"
        );
    }

    @Test
    void reportsASpaceWrittenAsItsEscape(@TempDir Path directory) {
        List<String> literals = List.of("\"a\\sb\"", "'\\s'", OPENING + "a\\sb" + CLOSING, "\"a\\s\"");
        assertEquals(
            List.of(), FormCases.unreported(directory, SPACE, sources(literals)), "each escaped space is reported"
        );
    }

    @Test
    void leavesAPatternARunAndATrailingTextBlockSpaceAlone(@TempDir Path directory) {
        List<String> literals = List.of(
            "\"a\\\\sb\"", "\"a\\s\\s\\sb\"", OPENING + "kept\\s\nnext" + CLOSING, OPENING + "kept\\s" + CLOSING,
            "\"a b\""
        );
        assertEquals(List.of(), FormCases.reported(directory, SPACE, sources(literals)), "no other space is reported");
    }

    private static List<String> sources(List<String> literals) {
        return literals.stream().map(LiteralCheckstyleTest::source).toList();
    }

    private static String source(String literal) {
        return """
            class Sample {
                Object value = %s;
            }
            """.formatted(literal);
    }
}
