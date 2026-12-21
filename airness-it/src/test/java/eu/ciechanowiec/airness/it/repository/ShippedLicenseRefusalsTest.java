package eu.ciechanowiec.airness.it.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

// What the shade may not do to the license obligations of what it packs: drop the inherited filters, ship a
// dependency's license file at a generic path, or merge or relocate a library offered under LGPL alone.
@Tag("repository")
@ResourceLock("repository")
class ShippedLicenseRefusalsTest {

    private static final String DROPPED_FILTERS = "Shade configurations that drop the inherited filters";

    @Test
    void aProjectFilterMergedOverTheInheritedOneIsRefused() {
        assertEquals(1, Run.MERGED.status(), Run.MERGED::toString);
    }

    @Test
    void theRefusalNamesTheDroppedInheritedFilter() {
        assertTrue(Run.MERGED.matches(DROPPED_FILTERS), Run.MERGED::toString);
    }

    @Test
    void theRefusalNamesTheAttributeThatAppends() {
        assertTrue(Run.MERGED.matches("combine[.]children=\"append\""), Run.MERGED::toString);
    }

    @Test
    void aProjectFilterAppendedToTheInheritedOneIsAccepted() {
        assertFalse(Run.APPENDED.matches(DROPPED_FILTERS), Run.APPENDED::toString);
    }

    @Test
    void aDependencyLicenseFileAtAGenericPathIsRefused() {
        assertEquals(1, Run.GENERIC.status(), Run.GENERIC::toString);
    }

    @Test
    void theRefusalNamesTheGenericPathRule() {
        assertTrue(Run.GENERIC.matches("Third-party license files at a generic archive path"), Run.GENERIC::toString);
    }

    @Test
    void theRefusalNamesTheDependencyFile() {
        assertTrue(Run.GENERIC.matches("META-INF/LICENSE[.]txt"), Run.GENERIC::toString);
    }

    @Test
    void anLgplOnlyLibraryShadedIntoTheArchiveIsRefused() {
        assertEquals(1, Run.LGPL.status(), Run.LGPL::toString);
    }

    @Test
    void theRefusalNamesTheMergedLgplLibrary() {
        assertTrue(
            Run.LGPL.matches(
                "com[.]github[.]spotbugs:spotbugs-annotations:jar:4[.]9[.]8: its entries are shaded into the archive"
            ),
            Run.LGPL::toString
        );
    }

    @Test
    void theDualLicensedLibraryShipsUnderItsOtherChoice() {
        assertFalse(Run.LGPL.matches("logback-core:jar:1[.]5[.]38: its"), Run.LGPL::toString);
    }

    @Test
    void anLgplOnlyLibraryRelocatedIntoTheArchiveIsRefused() {
        assertEquals(1, Run.RELOCATED.status(), Run.RELOCATED::toString);
    }

    @Test
    void theRefusalNamesTheRelocation() {
        assertTrue(
            Run.RELOCATED.matches(
                "spotbugs-annotations:jar:4[.]9[.]8: the packaging relocates its classes under edu/umd/cs/findbugs/"
            ),
            Run.RELOCATED::toString
        );
    }

    @Test
    void aLibraryArchiveCarriesNoNotices() {
        assertFalse(
            Run.LIBRARY_LISTING.matches("^META-INF/THIRD-PARTY-NOTICES[.]txt$"),
            "the notices reached a library archive" + System.lineSeparator() + Run.LIBRARY_LISTING
        );
    }

    @Test
    void aLibraryThatDeclaresAnLgplDependencyShipsNothingUnderLgpl() {
        assertEquals(0, Run.LIBRARY.status(), Run.LIBRARY::toString);
    }

    /**
     * The steps of the shipped-licenses consumer the tests read.
     */
    private static final class Run {

        private static final Execution MERGED = ShippedLicenseFixtures.execution("shipped_merged_filters");
        private static final Execution APPENDED = ShippedLicenseFixtures.execution("shipped_appended_filters");
        private static final Execution GENERIC = ShippedLicenseFixtures.execution("shipped_generic");
        private static final Execution LGPL = ShippedLicenseFixtures.execution("shipped_lgpl");
        private static final Execution RELOCATED = ShippedLicenseFixtures.execution("shipped_relocated");
        private static final Execution LIBRARY_LISTING = ShippedLicenseFixtures.execution("shipped_library_listing");
        private static final Execution LIBRARY = ShippedLicenseFixtures.execution("shipped_library");
    }
}
