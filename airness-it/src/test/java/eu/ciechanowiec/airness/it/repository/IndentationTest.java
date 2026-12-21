package eu.ciechanowiec.airness.it.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

// Indentation is held to the managed .editorconfig in every tracked text file: the whitespace indent_style names,
// and in YAML each nesting step at indent_size. A format whose syntax is a tab, such as a make recipe, indents with
// one, and tab-separated data is exempt by role, as the editorconfig check exempts it.
@Tag("repository")
@ResourceLock("repository")
class IndentationTest {

    private static final String INDENTATION = "airness:indentation";

    private static final String MAKEFILE = """
        build:
        \tmvn verify
        """;

    private static final String TABLE = """
        name\tvalue
        \tsecond column only
        """;

    private static final String NOTES = """
        # Notes

        \tIndented with a tab.
        """;

    private static final String APPLICATION = """
        spring:
            datasource:
                url: jdbc:postgresql://localhost/app
        """;

    @Test
    void aTreeIndentedAsItsEditorconfigDeclaresPasses() {
        assertEquals(0, Run.CONFORMING.status(), Run.CONFORMING::toString);
    }

    @Test
    void theCheckReadTheTrackedTree() {
        assertTrue(Run.CONFORMING.matches("Indentation read [1-9][0-9]* tracked file"), Run.CONFORMING::toString);
    }

    @Test
    void aDepartingTreeFailsTheCheck() {
        assertEquals(1, Run.DEPARTING.status(), Run.DEPARTING::toString);
    }

    @Test
    void aTabIndentedFileNamesIndentStyleAndItsLine() {
        assertTrue(
            Run.DEPARTING.matches("notes[.]md: indent_style = space, but line 3 indents with a tab"),
            Run.DEPARTING::toString
        );
    }

    @Test
    void aFourSpaceYamlFileNamesIndentSizeAndItsStep() {
        assertTrue(
            Run.DEPARTING.matches(
                "src/main/resources/application[.]yml: indent_size = 2, but line 2 nests 4 columns deeper than line 1"
            ),
            Run.DEPARTING::toString
        );
    }

    @Test
    void theMakeRecipeAndTheTabSeparatedDataStayClean() {
        assertFalse(Run.DEPARTING.matches("Makefile: |table[.]tsv: "), Run.DEPARTING::toString);
    }

    /**
     * The builds every test reads, run once and in this order when the first test reaches them.
     */
    private static final class Run {

        private static final Consumer CONSUMER = Consumer.copy("indentation").write("Makefile", MAKEFILE)
            .write("table.tsv", TABLE);
        private static final Execution CONFORMING = CONSUMER.maven("indentation_conforming", INDENTATION);
        private static final Execution DEPARTING = CONSUMER.write("notes.md", NOTES)
            .write("src/main/resources/application.yml", APPLICATION).maven("indentation_departing", INDENTATION);
    }
}
