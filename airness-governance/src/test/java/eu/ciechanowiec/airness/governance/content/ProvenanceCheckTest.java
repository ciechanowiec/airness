package eu.ciechanowiec.airness.governance.content;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.governance.GitFixture;
import eu.ciechanowiec.airness.governance.Verdicts;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * A committed binary of a kind that is usually someone else's work declares its copyright and an admitted license
 * beside it, and the declarations beneath a module are what its notices name. A file the build downloads declares
 * the same in the module that downloads it.
 */
class ProvenanceCheckTest {

    private static final String HEADLINE = "Committed third-party binaries without a provenance declaration";
    private static final String DOWNLOADED = "Downloaded files without a provenance declaration";
    private static final String EMBEDDED = "Embedded components with an incomplete or refused declaration";
    private static final String SIDECAR = ".license";
    private static final String GEM = "pdf/src/main/embedded/prawn-2.4.0.gem";
    private static final String REFUSED = "SPDX-FileCopyrightText: 2024 Vendor\nSPDX-License-Identifier: SSPL-1.0\n";
    private static final String MODEL_URL = "https://models.example/v1/det.onnx";
    private static final String MODEL = "models/src/main/downloads/det.onnx";
    private static final byte[] BYTES = {0, 1, 2};
    private static final String WASM = "src/main/resources/codec.wasm";
    private static final String VENDOR = "SPDX-FileCopyrightText: 2024 Vendor\nSPDX-License-Identifier: Apache-2.0\n";
    private static final String OWN
        = "SPDX-FileCopyrightText: 2026 Us\nSPDX-License-Identifier: LicenseRef-Proprietary\n";
    private static final Set<String> ADMITTED = Set.of("Apache-2.0", "LicenseRef-Proprietary");

    private static List<String> offences(Path root) {
        return Verdicts.offences(new ProvenanceCheck(root, ADMITTED::contains).findings(), HEADLINE);
    }

    @Test
    void refusesABinaryWithoutACompleteDeclaration() {
        Path root = new GitFixture("provenance-missing")
            .write(WASM, BYTES)
            .write("fonts/body.woff2", BYTES)
            .write("fonts/body.woff2.license", "SPDX-License-Identifier: Apache-2.0\n")
            .write("lib/codec.so", BYTES)
            .write("lib/codec.so.license", VENDOR + "SPDX-License-Identifier: MIT\n")
            .write("Makefile", "all:\n")
            .root();
        assertEquals(
            List.of(
                "fonts/body.woff2: no fonts/body.woff2.license with both lines",
                "lib/codec.so: no lib/codec.so.license with both lines",
                WASM + ": no " + WASM + ".license with both lines"
            ),
            offences(root).stream().sorted().toList()
        );
    }

    @Test
    void refusesALicenseNeitherAdmittedNorTheProjectsOwn() {
        Path root = new GitFixture("provenance-refused")
            .write(WASM, BYTES)
            .write(WASM + SIDECAR, REFUSED)
            .root();
        assertEquals(
            List.of(WASM + ": SSPL-1.0 is neither admitted by the license allowlist nor the project's own"),
            offences(root)
        );
    }

    @Test
    void acceptsAnAdmittedOrOwnLicenseAndLeavesImagesAlone() {
        Path root = new GitFixture("provenance-declared")
            .write(WASM, BYTES)
            .write(WASM + SIDECAR, VENDOR)
            .write("lib/own.so", BYTES)
            .write("lib/own.so.license", OWN)
            .write("docs/diagram.png", BYTES)
            .root();
        assertEquals(List.of(), offences(root));
    }

    @Test
    void listsTheDeclarationsBeneathOneDirectory() {
        Path root = new GitFixture("provenance-module")
            .write("web/" + WASM, BYTES)
            .write("web/" + WASM + SIDECAR, VENDOR)
            .write("other/lib.so", BYTES)
            .write("other/lib.so.license", "SPDX-FileCopyrightText: 2024 Other\nSPDX-License-Identifier: Apache-2.0\n")
            .root();
        assertEquals(
            List.of(Path.of("web/" + WASM)),
            ProvenanceCheck.declared(root, root.resolve("web")).stream().map(ProvenanceCheck.Declaration::file).toList()
        );
    }

    @Test
    void refusesADownloadWithoutACompleteDeclarationInItsModule() {
        Path root = new GitFixture("provenance-download-missing")
            .write("models/src/main/downloads/rec.onnx.license", "SPDX-FileCopyrightText: 2024 Vendor\n")
            .root();
        List<Download> downloads = List.of(
            Download.of(root.resolve("models"), MODEL_URL, "det.onnx"),
            Download.of(root.resolve("models"), "https://models.example/v1/rec.onnx", "rec.onnx")
        );
        assertEquals(
            List.of(
                MODEL + ": no " + MODEL + ".license with both lines (downloaded from " + MODEL_URL + ")",
                "models/src/main/downloads/rec.onnx: no models/src/main/downloads/rec.onnx.license with both lines"
                    + " (downloaded from https://models.example/v1/rec.onnx)"
            ),
            Verdicts.offences(new ProvenanceCheck(root, ADMITTED::contains, downloads).findings(), DOWNLOADED)
        );
    }

    @Test
    void refusesADownloadUnderALicenseNeitherAdmittedNorTheProjectsOwn() {
        Path root = new GitFixture("provenance-download-refused")
            .write(MODEL + SIDECAR, REFUSED)
            .root();
        List<Download> downloads = List.of(Download.of(root.resolve("models"), MODEL_URL, "det.onnx"));
        assertEquals(
            List.of(
                MODEL
                    + ": SSPL-1.0 is neither admitted by the license allowlist nor the project's own (downloaded from "
                    + MODEL_URL + ")"
            ),
            Verdicts.offences(new ProvenanceCheck(root, ADMITTED::contains, downloads).findings(), DOWNLOADED)
        );
    }

    @Test
    void acceptsADownloadItsModuleDeclaresAndReadsTheDeclaration() {
        Path root = new GitFixture("provenance-download-declared").write(MODEL + SIDECAR, VENDOR).root();
        Download download = Download.of(root.resolve("models"), MODEL_URL, "det.onnx");
        assertEquals(
            List.of(),
            Verdicts.offences(new ProvenanceCheck(root, ADMITTED::contains, List.of(download)).findings(), DOWNLOADED)
        );
        assertEquals("Apache-2.0", download.declaration().orElseThrow().license());
        assertEquals(List.of(), offences(root), "a declaration of a download is no committed binary of its own");
    }

    @Test
    void refusesAnEmbeddedComponentWithAnIncompleteOrRefusedDeclaration() {
        Path root = new GitFixture("provenance-embedded-refused")
            .write(GEM + SIDECAR, "SPDX-License-Identifier: Ruby\n")
            .write("pdf/src/main/embedded/rouge-3.30.0.gem.license", REFUSED)
            .root();
        assertEquals(
            List.of(
                GEM + ": no " + GEM + ".license with both lines",
                "pdf/src/main/embedded/rouge-3.30.0.gem: SSPL-1.0 is neither admitted by the license allowlist nor the"
                    + " project's own"
            ),
            Verdicts.offences(new ProvenanceCheck(root, ADMITTED::contains).findings(), EMBEDDED).stream().sorted()
                .toList()
        );
    }

    @Test
    void listsTheEmbeddedComponentsOneModuleDeclares() {
        Path root = new GitFixture("provenance-embedded-declared")
            .write(GEM + SIDECAR, VENDOR)
            .write("other/src/main/embedded/rouge-3.30.0.gem.license", VENDOR)
            .write("pdf/src/main/resources/codec.wasm.license", VENDOR)
            .write("pdf/src/main/embedded/codec.wasm", BYTES)
            .write("pdf/src/main/embedded/codec.wasm.license", VENDOR)
            .root();
        assertEquals(
            List.of(), Verdicts.offences(new ProvenanceCheck(root, ADMITTED::contains).findings(), EMBEDDED)
        );
        assertEquals(
            List.of(root.resolve(GEM)), ProvenanceCheck.embedded(root, root.resolve("pdf")),
            "a declaration beside a committed file declares that file, and another module's declarations are its own"
        );
    }
}
