package eu.ciechanowiec.airness.governance.artifact;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.governance.ArchiveFixture;
import eu.ciechanowiec.airness.governance.content.ProvenanceCheck;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * An archive says which of its files are declared, and a declaration without its file or its lines says nothing.
 */
class SidecarsTest {

    private static final String COMPLETE = "SPDX-FileCopyrightText: 2020 Author\nSPDX-License-Identifier: OFL-1.1\n";

    @TempDir
    private Path directory;

    @Test
    void readsEachCompleteDeclarationBesideItsFile() {
        Path archive = new ArchiveFixture(this.directory).jar(
            Map.of(
                "a/font.ttf", "font", "a/font.ttf.license", COMPLETE, "a/gone.ttf.license", COMPLETE,
                "a/model.onnx", "model", "a/model.onnx.license", "SPDX-License-Identifier: MIT\n"
            )
        );
        assertEquals(
            Map.of("a/font.ttf", new ProvenanceCheck.Declaration(Path.of("a/font.ttf"), "OFL-1.1", COMPLETE)),
            Sidecars.of(archive)
        );
    }
}
