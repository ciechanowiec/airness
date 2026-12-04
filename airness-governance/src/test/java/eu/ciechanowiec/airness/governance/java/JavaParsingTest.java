package eu.ciechanowiec.airness.governance.java;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class JavaParsingTest {

    private static final Path SOURCE = Path.of("Sample.java");

    @Test
    void handsTheReadingTheParsedUnitAndItsPositions() {
        long start = JavaParsing.parsed(
            SOURCE, "class Sample {\n}\n", "a sample",
            (unit, positions) -> positions.getStartPosition(unit, unit.getTypeDecls().getFirst())
        );
        assertEquals(0, start, "the positions belong to the unit that was read");
    }

    @Test
    void namesTheLineOfASourceThatDoesNotParse() {
        IllegalArgumentException failure = assertThrows(
            IllegalArgumentException.class,
            () -> JavaParsing.parsed(
                SOURCE, "class Sample {\n  void broken( {\n}\n", "a sample", (unit, _) -> unit
            )
        );
        String message = String.valueOf(failure.getMessage());
        assertTrue(
            message.startsWith("Sample.java: cannot read a sample: [line 2:"),
            "the failure names the source, what was read and the line: " + message
        );
    }
}
