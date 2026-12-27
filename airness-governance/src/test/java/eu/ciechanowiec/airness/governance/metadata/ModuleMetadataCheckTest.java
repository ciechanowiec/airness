package eu.ciechanowiec.airness.governance.metadata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.Findings;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * A module publishes the addresses its parent declares, and a proprietary one names its owner.
 */
class ModuleMetadataCheckTest {

    private static final String HOME = "https://git.sample.org/tracker";
    private static final String TRACKER = "org.sample:tracker";
    private static final ProjectOwnership OPEN = new ProjectOwnership(List.of("MIT"), List.of("Sample Developer"), "");

    @Test
    void refusesAnAddressMavenAppendedTheModuleNameTo() {
        List<Findings> findings = new ModuleMetadataCheck(
            List.of(
                new InheritedAddress("url", TRACKER, HOME, HOME + "/web"),
                new InheritedAddress("scm/url", TRACKER, HOME, HOME)
            ), OPEN
        ).findings();
        assertEquals(
            List.of("url https://git.sample.org/tracker/web is https://git.sample.org/tracker in org.sample:tracker"),
            findings.getFirst().offences()
        );
        assertTrue(findings.getLast().clean(), "an open product names its developers as its holders");
    }

    @Test
    void refusesProprietaryCodeWithoutAnOwner() {
        assertEquals(
            List.of("<organization> is not declared beside LicenseRef-Proprietary"), proprietary(" ")
        );
        assertEquals(List.of(), proprietary("Sample Organization"));
    }

    private static List<String> proprietary(String organization) {
        return new ModuleMetadataCheck(
            List.of(),
            new ProjectOwnership(List.of("LicenseRef-Proprietary"), List.of("Sample Developer"), organization)
        ).findings().getLast().offences();
    }
}
