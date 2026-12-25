package org.sample;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.web.AccessibilityLevel;
import eu.ciechanowiec.airness.web.AxeAudit;
import eu.ciechanowiec.airness.web.AxeLibrary;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class PageAccessibilityTest {

    private static final Pattern ENABLED = Pattern.compile("\"([a-z-]+)\": \\{ \"enabled\": true }");

    @Test
    void readsEveryVerdictTheRulesReport() {
        assertEquals(List.of(), AxeAudit.of(List.of()).problems(), AxeLibrary.version());
    }

    @Test
    void asksOnlyRulesTheClasspathDefines() {
        String library = AxeLibrary.rules();
        List<String> rules = ENABLED.matcher(AxeAudit.OPTIONS).results().map(found -> found.group(1)).toList();
        assertTrue(rules.contains("color-contrast-enhanced"), AxeAudit.OPTIONS);
        rules.forEach(rule -> assertTrue(library.contains("id:\"" + rule + "\""), rule));
        String raised = AxeAudit.script(AccessibilityLevel.AAA, AccessibilityLevel.AAA);
        assertTrue(raised.contains("const levels = {\"targetSize\": \"AAA\", \"contrast\": \"AAA\"};"), raised);
        assertTrue(raised.contains("\"minSize\": 44"), raised);
    }
}
