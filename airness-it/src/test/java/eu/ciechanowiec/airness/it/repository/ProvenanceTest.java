package eu.ciechanowiec.airness.it.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.ConsumerSteps;
import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

// A binary the project commits and a file its build downloads each need a declaration of where they came from, which
// the generated notices then name.
@Tag("repository")
@ResourceLock("repository")
class ProvenanceTest {

    @Test
    void aCommittedWebAssemblyModuleWithoutProvenanceIsRefused() {
        assertEquals(1, Run.BINARY_MISSING.status(), Run.BINARY_MISSING::toString);
    }

    @Test
    void theRefusalNamesTheBinary() {
        assertTrue(
            Run.BINARY_MISSING.matches("src/main/resources/codec[.]wasm: no src/main/resources/codec[.]wasm[.]license"),
            Run.BINARY_MISSING::toString
        );
    }

    @Test
    void aDeclaredWebAssemblyModuleIsAccepted() {
        assertEquals(0, Run.BINARY_DECLARED.status(), Run.BINARY_DECLARED::toString);
    }

    @Test
    void theDeclaredBinaryIsNamedInTheNotices() {
        assertTrue(
            ConsumerSteps.anyLineMatches(
                ShippedLicenseFixtures.declaredBinaryNotices(), "^ +src/main/resources/codec[.]wasm$"
            ),
            "THIRD-PARTY-NOTICES.txt did not name src/main/resources/codec.wasm"
        );
    }

    @Test
    void aDownloadedFileWithoutProvenanceIsRefused() {
        assertEquals(1, Run.DOWNLOAD_MISSING.status(), Run.DOWNLOAD_MISSING::toString);
    }

    @Test
    void theRefusalNamesTheDeclarationAndTheAddress() {
        assertTrue(
            Run.DOWNLOAD_MISSING.matches(
                "src/main/downloads/detection[.]onnx: no src/main/downloads/detection[.]onnx[.]license with both lines"
                    + " [(]downloaded from https://models[.]example[.]invalid/v1/detection[.]onnx[)]"
            ),
            Run.DOWNLOAD_MISSING::toString
        );
    }

    @Test
    void aDeclaredDownloadIsAccepted() {
        assertEquals(0, Run.DOWNLOAD_DECLARED.status(), Run.DOWNLOAD_DECLARED::toString);
    }

    @Test
    void theDeclaredDownloadIsNamedInTheNoticesByItsAddress() {
        assertTrue(
            ConsumerSteps.anyLineMatches(
                ShippedLicenseFixtures.declaredDownloadNotices(),
                "^ +https://models[.]example[.]invalid/v1/detection[.]onnx$"
            ),
            "THIRD-PARTY-NOTICES.txt did not name the download address"
        );
    }

    /**
     * The provenance steps of the shipped-licenses consumer the tests read.
     */
    private static final class Run {

        private static final Execution BINARY_MISSING = ShippedLicenseFixtures.execution("provenance_missing");
        private static final Execution BINARY_DECLARED = ShippedLicenseFixtures.execution("provenance_declared");
        private static final Execution DOWNLOAD_MISSING = ShippedLicenseFixtures.execution(
            "provenance_download_missing"
        );
        private static final Execution DOWNLOAD_DECLARED = ShippedLicenseFixtures.execution(
            "provenance_download_declared"
        );
    }
}
