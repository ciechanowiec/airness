package eu.ciechanowiec.airness.it.templates;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("templates")
@ResourceLock("templates")
class MessageParityTest {

    private static final String MESSAGES = """
        room.name=Name
        room.code=Code
        room.name=Name again
        """;

    private static final String POLISH_MESSAGES = """
        room.name=Nazwa
        """;

    @Test
    void aBundleDivergenceReportsWithoutFailing() {
        assertEquals(0, Run.REPORT_ONLY.status(), Run.REPORT_ONLY::toString);
    }

    @Test
    void theDivergenceNamesTheLanguageThatLacksTheName() {
        assertTrue(
            Run.REPORT_ONLY.matches("messages_pl[.]properties: room[.]code is declared by messages[.]properties"),
            Run.REPORT_ONLY::toString
        );
    }

    @Test
    void aNameDeclaredTwiceNamesTheLineItRepeatsOn() {
        assertTrue(
            Run.REPORT_ONLY.matches("messages[.]properties:3: room[.]name is declared again here"),
            Run.REPORT_ONLY::toString
        );
    }

    @Test
    void aBundleDivergenceFailsEnforcement() {
        assertEquals(1, Run.ENFORCEMENT.status(), Run.ENFORCEMENT::toString);
    }

    @Test
    void enforcementNamesTheLanguageThatLacksTheName() {
        assertTrue(Run.ENFORCEMENT.matches("messages_pl[.]properties: room[.]code"), Run.ENFORCEMENT::toString);
    }

    /**
     * The builds every test reads, run once, when the first test reaches them.
     */
    private static final class Run {

        private static final Consumer CONSUMER = Consumer.copy("message-parity")
            .write("src/main/resources/messages.properties", MESSAGES)
            .write("src/main/resources/messages_pl.properties", POLISH_MESSAGES);
        private static final Execution REPORT_ONLY = CONSUMER.maven(
            "parity_report_only", "airness:message-parity", "-Dairness.enforce=false"
        );
        private static final Execution ENFORCEMENT = CONSUMER.maven("parity_enforcement", "airness:message-parity");
    }
}
