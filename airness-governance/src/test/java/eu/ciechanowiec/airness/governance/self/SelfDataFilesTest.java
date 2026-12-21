package eu.ciechanowiec.airness.governance.self;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.SelfModules;
import eu.ciechanowiec.airness.governance.content.DataFileCheck;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Airness holds its own JSON and YAML files to the syntax rule it ships, the lock files and the other files a
 * generator writes included, since no file here needs the generated exemption to pass.
 */
class SelfDataFilesTest {

    @Test
    void parsesEveryOwnJsonAndYamlFileWithEachKeyGivenOnce() {
        DataFileCheck check = new DataFileCheck(SelfModules.repository(), List.of());
        assertAll(
            () -> assertTrue(check.scanned() > 0, "a check that read nothing proves nothing about this repository"),
            () -> assertEquals(List.of(), SelfFindings.broken(check.findings()))
        );
    }
}
