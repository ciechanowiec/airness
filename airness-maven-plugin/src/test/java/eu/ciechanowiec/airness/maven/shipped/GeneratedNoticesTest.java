package eu.ciechanowiec.airness.maven.shipped;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import eu.ciechanowiec.airness.governance.artifact.ArtifactNotices;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The finished-archive check reads back the notices and the LGPL-only archives the generator wrote, and a module
 * that ships no component leaves neither file behind.
 */
class GeneratedNoticesTest {

    private static final String TEXT = "THIRD-PARTY NOTICES\n";
    private static final String LICENSE = "consumer 1.0\n\nLicensed under MIT-0.\n";

    @TempDir
    private Path build;

    @Test
    void readsBackTheNoticesAndTheLgplOnlyMavenArchives() {
        GeneratedNotices notices = new GeneratedNotices(this.build);
        Path lgpl = this.build.resolve("lgpl.jar");
        String mit = this.build.resolve("mit.jar").toString();
        notices.write(
            TEXT, LICENSE, List.of(
                GeneratedNotices.location(GeneratedNotices.MAVEN).put(GeneratedNotices.ARCHIVE, lgpl.toString())
                    .put(GeneratedNotices.NAME, "org.lgpl:lgpl:jar:1").put(GeneratedNotices.LGPL, true),
                GeneratedNotices.location(GeneratedNotices.MAVEN).put(GeneratedNotices.ARCHIVE, mit)
                    .put(GeneratedNotices.NAME, "org.mit:mit:jar:1").put(GeneratedNotices.LGPL, false),
                GeneratedNotices.location("npm").put(GeneratedNotices.NAME, "pkg:npm/lgpl@1")
                    .put(GeneratedNotices.LGPL, true)
            ), List.of()
        );
        assertEquals(
            new ArtifactNotices(TEXT, Map.of(lgpl, "org.lgpl:lgpl:jar:1"), List.of(), List.of(), LICENSE),
            notices.artifactNotices(List.of(), List.of()),
            "an npm package is the node build gate's to read"
        );
    }

    @Test
    @SneakyThrows
    void namesTheOutputsTheArchivePacksForTheNodeBuildGate() {
        Path classes = this.build.resolve("classes");
        new GeneratedNotices(this.build).write(
            TEXT, LICENSE, List.of(GeneratedNotices.location("file").put(GeneratedNotices.NAME, "a.wasm")), List.of(
                classes
            )
        );
        JsonNode document = new ObjectMapper().readTree(
            this.build.resolve(GeneratedNotices.DIRECTORY).resolve("components.json").toFile()
        );
        assertEquals(classes.toString(), document.path("outputs").path(0).asText(), document.toString());
    }

    @Test
    void removesEveryFileWhenTheModuleShipsNothing() {
        GeneratedNotices notices = new GeneratedNotices(this.build);
        notices.write(
            TEXT, LICENSE, List.of(GeneratedNotices.location("file").put(GeneratedNotices.NAME, "a.wasm")), List.of()
        );
        notices.write("", LICENSE, List.of(), List.of(this.build));
        assertAll(
            () -> assertFalse(Files.exists(notices.notices())),
            () -> assertFalse(Files.exists(notices.productLicense())),
            () -> assertEquals(ArtifactNotices.NONE, notices.artifactNotices(List.of(), List.of()))
        );
    }
}
