package eu.ciechanowiec.airness.governance.software;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.Repository;
import eu.ciechanowiec.airness.governance.SelfModules;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class LicenseConditionsTest {

    private static final Pattern ALLOWED = Pattern.compile("<includedLicense>([^<]+)</includedLicense>");
    private static final LicenseConditions CONDITIONS = LicenseConditions.shipped();

    @Test
    void summarizesEveryLicenseTheBuildAllows() {
        String root = Repository.read(SelfModules.repository().resolve("pom.xml"));
        List<String> allowed = ALLOWED.matcher(root).results().map(license -> license.group(1)).distinct().toList();
        assertFalse(allowed.isEmpty(), "a check that read no license proves nothing");
        assertEquals(
            List.of(), allowed.stream().filter(license -> !CONDITIONS.summarizes(license)).toList(),
            "add the main conditions of the license to license-conditions.properties"
        );
    }

    @Test
    void linksOnlyTheLicensesTheSpdxListHoldsByThatName() {
        assertEquals("https://spdx.org/licenses/MIT.html", CONDITIONS.row("MIT").page());
        assertEquals("", CONDITIONS.row("GPL-2.0-with-classpath-exception").page());
        assertEquals("", CONDITIONS.row("Public Domain").page());
        assertEquals("", CONDITIONS.row("SAX License").page());
        assertTrue(CONDITIONS.row("SAX License").condition().startsWith("No summary is available."));
    }

    @Test
    void needsNoTextOnlyWhereSomeChoiceAsksForNothing() {
        assertTrue(CONDITIONS.free("MIT OR 0BSD"));
        assertFalse(CONDITIONS.free("MIT AND 0BSD"));
        assertFalse(CONDITIONS.free(""));
        assertEquals(List.of("MIT", "0BSD", "ISC"), LicenseConditions.named("(MIT AND 0BSD) OR ISC").toList());
        assertEquals(
            List.of("Some License (BSD-3)", "MIT"), LicenseConditions.named("Some License (BSD-3) OR MIT").toList(),
            "a parenthesis can belong to the name of a license"
        );
    }
}
