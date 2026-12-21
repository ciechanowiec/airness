package eu.ciechanowiec.airness.it.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

// The notices, product license and manifest of a shaded archive, taken out of the first archive the consumer packs.
@Tag("repository")
@ResourceLock("repository")
class ShippedNoticesTest {

    private static final String NOTICES = "notices.txt";
    private static final String PRODUCT = "product.txt";

    @Test
    void aShadedArchiveWithTheGeneratedNoticesIsAccepted() {
        assertEquals(0, Run.ACCEPT.status(), Run.ACCEPT::toString);
    }

    @Test
    void theNoticesOpenBySayingWhatTheFileIs() {
        assertNotices("^WHAT THIS FILE IS$");
    }

    @Test
    void theIndexNamesAComponentByItsNumber() {
        assertNotices("^ +[\\[][0-9]+[\\]]  javax[.]inject:javax[.]inject [.]+ 1 +Apache-2[.]0$");
    }

    @Test
    void aComponentWithNoLicenseFileOfItsOwnHasASection() {
        assertNotices("^[\\[][0-9]+[\\]] javax[.]inject:javax[.]inject 1$");
    }

    @Test
    void theSectionKeepsTheFullCoordinate() {
        assertNotices("^ +javax[.]inject:javax[.]inject:jar:1$");
    }

    @Test
    void theApacheTextAnswersForTheComponentWithoutOne() {
        assertNotices("^LICENSE TEXT: Apache-2[.]0$");
    }

    @Test
    void aDependencyLicenseFileIsAttributedToItsComponent() {
        assertNotices("^  ---- begin META-INF/LICENSE[.]txt ----$");
    }

    @Test
    void aDualLicensedComponentRecordsTheChoiceMade() {
        assertNotices("^  License:    EPL-2[.]0, full text under \"LICENSE TEXT: EPL-2[.]0\"$");
    }

    @Test
    void aDualLicensedComponentNamesTheOtherChoice() {
        assertNotices("^  Also offered under:  LGPL-2[.]1-only$");
    }

    @Test
    void aWeakCopyleftComponentNamesWhereItsSourceIs() {
        assertNotices("^  Source:     ");
    }

    @Test
    void theSourceNamesTheSourcesArtifact() {
        assertNotices("ch[.]qos[.]logback:logback-core:jar:sources:1[.]5[.]38");
    }

    @Test
    void theInheritedShadeFilterKeepsDependencyLegalAndDocumentationFilesOut() {
        assertFalse(
            Run.LISTING.matches("^(META-INF/)?(LICENSE|NOTICE|README)([.](txt|md))?$"),
            "a dependency LICENSE, NOTICE or README shipped" + System.lineSeparator() + Run.LISTING
        );
    }

    @Test
    void theNoticesTitleNamesTheProductAndItsVersion() {
        assertNotices("^ {2,}[^ ].* 9[.]4[.]2$");
    }

    @Test
    void theNoticesNameTheProductLicense() {
        assertNotices(" is licensed under LicenseRef-Proprietary, as PRODUCT-LICENSE[.]txt,");
    }

    @Test
    void theArchiveCarriesTheProductLicense() {
        assertTrue(
            Run.CONSUMER.fileMatches(PRODUCT, "^[^ ].* is licensed under LicenseRef-Proprietary[.]$"),
            "product.txt did not match"
        );
    }

    @Test
    void aProprietaryProductReservesEveryRight() {
        assertTrue(Run.CONSUMER.fileMatches(PRODUCT, "^All rights reserved[.]$"), "product.txt did not match");
    }

    @Test
    void theManifestNamesTheProductVersion() {
        assertTrue(
            Run.CONSUMER.fileMatches("manifest.txt", "^Implementation-Version: 9[.]4[.]2"), "manifest.txt did not match"
        );
    }

    private static void assertNotices(String pattern) {
        assertTrue(Run.CONSUMER.fileMatches(NOTICES, pattern), () -> "notices.txt did not match /" + pattern + "/");
    }

    /**
     * The steps of the shipped-licenses consumer the tests read.
     */
    private static final class Run {

        private static final Consumer CONSUMER = ShippedLicenseFixtures.consumer();
        private static final Execution ACCEPT = ShippedLicenseFixtures.execution("shipped_accept");
        private static final Execution LISTING = ShippedLicenseFixtures.execution("shipped_listing");
    }
}
