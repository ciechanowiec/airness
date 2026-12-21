package eu.ciechanowiec.airness.it.analysis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

// The layout is held at validate like the other practices: a block written straight after the one above it and a
// nested element written on its parent's line are both refused, each named at its line.
@Tag("analysis")
@ResourceLock("analysis")
class PomLayoutTest {

    @Test
    void aPomLaidOutOtherwiseFailsValidation() {
        assertEquals(1, Run.LAYOUT.status(), Run.LAYOUT::toString);
    }

    @Test
    void theMissingBlankLineIsNamed() {
        assertTrue(
            Run.LAYOUT.matches("pom[.]xml:[0-9]+: no blank line between <parent> and <groupId>"),
            Run.LAYOUT::toString
        );
    }

    @Test
    void theElementOnItsParentLineIsNamed() {
        assertTrue(
            Run.LAYOUT.matches("pom[.]xml:[0-9]+: <license> follows other markup on its line"),
            Run.LAYOUT::toString
        );
    }

    /**
     * The build every test reads, run once, when the first test reaches it.
     */
    private static final class Run {

        private static final Execution LAYOUT = Consumer.copy("pom-layout")
            .edit("pom.xml", Run::laidOutOtherwise).maven("pom_layout", "validate");

        private static String laidOutOtherwise(String pom) {
            return pom.replaceFirst("( {4}</parent>\n)\n", "$1").replaceFirst(
                " {4}<licenses>\\s*<license>\\s*<name>([^<]*)</name>\\s*</license>\\s*</licenses>",
                "    <licenses><license><name>$1</name></license></licenses>"
            );
        }
    }
}
