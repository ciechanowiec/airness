package eu.ciechanowiec.airness.maven.shipped;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.maven.FixtureGit;
import eu.ciechanowiec.airness.maven.NpmFixture;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import lombok.SneakyThrows;
import org.apache.maven.plugin.logging.SystemStreamLog;
import org.apache.maven.project.MavenProject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The notices and the components file name one set of components, the packages other packages carry among them.
 */
class NoticesGenerationTest {

    private static final String BUSBOY = "pkg:npm/busboy?carried_by=left-pad%401.3.0&path=dist/busboy";

    @TempDir
    private Path directory;

    @Test
    @SneakyThrows
    void namesACarriedPackageInTheNoticesAndInTheComponentsFileWithItsOwnText() {
        MavenProject module = this.module(true);
        Files.writeString(
            Path.of(module.getBuild().getDirectory()).resolve("airness/node/projects/web/carried.json"),
            NpmFixture.CARRIED.replace(
                "\"packages\": []", """
                    "packages": [{"name": "busboy", "version": "", "license": "MIT", "carrier": "left-pad@1.3.0",
                      "path": "dist/busboy", "merged": false, "notices": {"LICENSE": "Copyright Brian White."}}]"""
            )
        );
        NoticesGeneration.Generated generated = this.generated(module);
        GeneratedNotices written = new GeneratedNotices(Path.of(module.getBuild().getDirectory()));
        assertAll(
            () -> assertTrue(generated.text().contains(BUSBOY), generated::text),
            () -> assertTrue(generated.text().contains("Copyright Brian White."), generated::text),
            () -> assertEquals(generated.text(), Files.readString(written.notices())),
            () -> assertEquals(
                List.of("pkg:npm/left-pad@1.3.0", BUSBOY), written.listed().stream().map(ListedComponent::name).toList()
            )
        );
    }

    @Test
    @SneakyThrows
    void namesWhereTheSourceOfACarriedCopyleftPackageIsObtained() {
        MavenProject module = this.module(true);
        String copy = """
            {"name": "%s", "version": "%s", "license": "MPL-2.0", "carrier": "left-pad@1.3.0", "path": "dist/og",
             "merged": false, "notices": {}}""";
        Files.writeString(
            Path.of(module.getBuild().getDirectory()).resolve("airness/node/projects/web/carried.json"),
            NpmFixture.CARRIED.replace(
                "\"packages\": []",
                "\"packages\": [" + copy.formatted("@vercel/og", "1.0.1") + ", " + copy.formatted("og", "") + ']'
            )
        );
        assertEquals(
            List.of(
                "", "https://www.npmjs.com/package/@vercel/og/v/1.0.1",
                "https://www.npmjs.com/package/left-pad/v/1.3.0, which carries it at dist/og"
            ), this.generated(module).shipped().stream().map(component -> component.notice().source()).toList()
        );
    }

    @Test
    void writesNothingForAModuleThatShipsNoComponent() {
        MavenProject module = this.module(false);
        module.getProperties().remove("airness.node.projects");
        module.setPackaging("jar");
        assertEquals("", this.generated(module).text());
        assertFalse(Files.exists(new GeneratedNotices(Path.of(module.getBuild().getDirectory())).notices()));
    }

    @SneakyThrows
    private MavenProject module(boolean evidence) {
        Path root = this.directory.toRealPath();
        FixtureGit.run(root, "init", "--quiet");
        return NpmFixture.module(root, evidence);
    }

    private NoticesGeneration.Generated generated(MavenProject module) {
        try (ReportMavenFixture maven = new ReportMavenFixture(this.directory)) {
            SystemStreamLog log = new SystemStreamLog();
            return new NoticesGeneration(
                new MavenLicenseMetadata(maven.builder(), maven.request()), maven.sources(log), List.of(module), log
            ).generate(module, this.directory.resolve("target/classes"), false);
        }
    }
}
