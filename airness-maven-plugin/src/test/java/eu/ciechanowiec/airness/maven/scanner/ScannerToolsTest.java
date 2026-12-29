package eu.ciechanowiec.airness.maven.scanner;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Properties;
import org.junit.jupiter.api.Test;

class ScannerToolsTest {

    @Test
    void requiresFilteredProducerPinsAndRejectsUnknownTools() {
        assertTrue(ScannerTools.image("checkov").contains("@sha256:"));
        assertTrue(ScannerTools.image("hadolint").contains("@sha256:"));
        assertTrue(ScannerTools.image("actionlint").contains("@sha256:"));
        assertTrue(ScannerTools.image("trivy").contains("@sha256:"));
        assertTrue(ScannerTools.image("nuclei").contains("@sha256:"));
        assertTrue(ScannerTools.image("tofu").startsWith("ghcr.io/opentofu/opentofu:"));
        assertTrue(ScannerTools.image("zizmor").startsWith("ghcr.io/zizmorcore/zizmor:"));
        assertThrows(IllegalArgumentException.class, () -> ScannerTools.image("unknown"));
        Properties pins = new Properties();
        pins.setProperty("checkov", "${checkov.image}");
        assertThrows(IllegalArgumentException.class, () -> ScannerTools.image(pins, "checkov"));
    }
}
