package eu.ciechanowiec.airness.maven.report.software;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.governance.software.SoftwareEvidence.Trait;
import eu.ciechanowiec.airness.maven.NpmFixture;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import lombok.SneakyThrows;
import org.apache.maven.project.MavenProject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CheckedTraitsTest {

    @TempDir
    private Path directory;

    @Test
    void claimsOnlyChecksWhoseGatesPassedWithTheirTools() {
        MavenProject project = NpmFixture.module(this.directory, true);
        assertEquals(Set.of(), CheckedTraits.of(List.of(project)));
        this.result("e2e", "passed", "mcr.microsoft.com/playwright:v1");
        this.result("image", "failed", "projectdiscovery/nuclei:v3");
        assertEquals(Set.of(Trait.BROWSER), CheckedTraits.of(List.of(project)));
        this.result("e2e", "passed", "");
        this.result("image", "passed", "projectdiscovery/nuclei:v3");
        project.getProperties().setProperty("airness.report.traits", "content");
        assertEquals(Set.of(Trait.PROBED, Trait.CONTENT), CheckedTraits.of(List.of(project)));
    }

    @SneakyThrows
    private void result(String gate, String status, String tool) {
        Files.writeString(
            this.directory.resolve("target/airness/node/projects/web").resolve(gate + ".json"),
            "{\"status\": \"" + status + "\", \"tools\": [\"" + tool + "\"]}"
        );
    }
}
