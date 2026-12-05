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
 * beside it, and the declarations beneath a module are what its notices name.
 */
class ProvenanceCheckTest {

    private static final String HEADLINE = "without a provenance declaration";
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
            .write(WASM + ".license", "SPDX-FileCopyrightText: 2024 Vendor\nSPDX-License-Identifier: SSPL-1.0\n")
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
            .write(WASM + ".license", VENDOR)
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
            .write("web/" + WASM + ".license", VENDOR)
            .write("other/lib.so", BYTES)
            .write("other/lib.so.license", "SPDX-FileCopyrightText: 2024 Other\nSPDX-License-Identifier: Apache-2.0\n")
            .root();
        assertEquals(
            List.of(Path.of("web/" + WASM)),
            ProvenanceCheck.declared(root, root.resolve("web")).stream().map(ProvenanceCheck.Declaration::file).toList()
        );
    }
}
