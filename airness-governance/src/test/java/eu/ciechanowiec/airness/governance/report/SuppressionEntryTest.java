package eu.ciechanowiec.airness.governance.report;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * An entry excuses an advisory in a package when it names the package's URL, qualifiers aside, and any identifier of
 * the advisory.
 */
class SuppressionEntryTest {

    private static final String CURL = "pkg:deb/ubuntu/curl@8.18.0-1ubuntu2.8";
    private static final String ADVISORY = "CVE-2026-1000";
    private static final SuppressionEntry ENTRY = new SuppressionEntry(
        Optional.of(CURL + "?arch=amd64&distro=ubuntu-26.04"), List.of(ADVISORY), "notes"
    );

    @Test
    void excusesTheNamedAdvisoryInTheNamedPackageWhateverItsQualifiers() {
        assertAll(
            () -> assertTrue(ENTRY.excuses(CURL + "?distro=ubuntu-26.04", List.of("UBUNTU-CVE-2026-1000", ADVISORY))),
            () -> assertTrue(ENTRY.excuses(CURL + "#subpath", List.of(ADVISORY))),
            () -> assertFalse(ENTRY.excuses(CURL, List.of("CVE-2026-1001"))),
            () -> assertFalse(ENTRY.excuses("pkg:deb/ubuntu/curl@8.18.0-1ubuntu2.9", List.of(ADVISORY))),
            () -> assertFalse(
                new SuppressionEntry(Optional.empty(), List.of(ADVISORY), "notes").excuses(CURL, List.of(ADVISORY))
            )
        );
    }

    @Test
    void dropsTheQualifiersAndTheSubpathOfAPackageUrl() {
        assertAll(
            () -> assertEquals(CURL, SuppressionEntry.unqualified(CURL + "?arch=amd64#lib")),
            () -> assertEquals(CURL, SuppressionEntry.unqualified(CURL + "#lib?x")),
            () -> assertEquals(CURL, SuppressionEntry.unqualified(CURL))
        );
    }
}
