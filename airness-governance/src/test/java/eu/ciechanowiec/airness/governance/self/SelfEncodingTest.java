package eu.ciechanowiec.airness.governance.self;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.SelfModules;
import eu.ciechanowiec.airness.governance.content.EncodingCheck;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Airness holds its own files to the encoding rule it ships.
 */
class SelfEncodingTest {

    @Test
    void holdsItsOwnTextFilesToUtf8() {
        EncodingCheck check = new EncodingCheck(SelfModules.repository());
        assertAll(
            () -> assertTrue(check.scanned() > 0, "a check that read nothing proves nothing about this repository"),
            () -> assertEquals(
                List.of(), check.findings().stream().filter(verdict -> !verdict.clean()).map(Findings::report).toList()
            )
        );
    }
}
