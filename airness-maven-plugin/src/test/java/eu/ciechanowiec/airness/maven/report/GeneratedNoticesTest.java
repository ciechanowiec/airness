package eu.ciechanowiec.airness.maven.report;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import eu.ciechanowiec.airness.governance.artifact.ArtifactNotices;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The finished-archive check reads back the notices and the LGPL-only archives the generator wrote, and a module
 * that ships no component leaves neither file behind.
 */
class GeneratedNoticesTest {

    private static final String TEXT = "THIRD-PARTY NOTICES\n";

    @TempDir
    private Path build;

    @Test
    void readsBackTheNoticesAndTheLgplOnlyMavenArchives() {
        GeneratedNotices notices = new GeneratedNotices(this.build);
        Path lgpl = this.build.resolve("lgpl.jar");
        String mit = this.build.resolve("mit.jar").toString();
        notices.write(
            TEXT, List.of(
                GeneratedNotices.location(GeneratedNotices.MAVEN).put(GeneratedNotices.ARCHIVE, lgpl.toString())
                    .put(GeneratedNotices.NAME, "org.lgpl:lgpl:jar:1").put(GeneratedNotices.LGPL, true),
                GeneratedNotices.location(GeneratedNotices.MAVEN).put(GeneratedNotices.ARCHIVE, mit)
                    .put(GeneratedNotices.NAME, "org.mit:mit:jar:1").put(GeneratedNotices.LGPL, false),
                GeneratedNotices.location("npm").put(GeneratedNotices.NAME, "pkg:npm/lgpl@1")
                    .put(GeneratedNotices.LGPL, true)
            )
        );
        assertEquals(
            new ArtifactNotices(TEXT, Map.of(lgpl, "org.lgpl:lgpl:jar:1"), List.of()),
            notices.artifactNotices(List.of(), List.of()),
            "an npm package is the node build gate's to read"
        );
    }

    @Test
    void removesBothFilesWhenTheModuleShipsNothing() {
        GeneratedNotices notices = new GeneratedNotices(this.build);
        notices.write(
            TEXT, List.of(GeneratedNotices.location("file").put(GeneratedNotices.NAME, "a.wasm"))
        );
        notices.write("", List.of());
        assertAll(
            () -> assertFalse(Files.exists(notices.notices())),
            () -> assertEquals(ArtifactNotices.NONE, notices.artifactNotices(List.of(), List.of()))
        );
    }
}
