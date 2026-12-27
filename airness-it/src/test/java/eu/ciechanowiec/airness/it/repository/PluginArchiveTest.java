package eu.ciechanowiec.airness.it.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.ModuleOutput;
import eu.ciechanowiec.airness.governance.artifact.ArtifactContentCheck;
import eu.ciechanowiec.airness.governance.artifact.ArtifactIdentity;
import eu.ciechanowiec.airness.it.Harness;
import java.nio.file.Path;
import java.util.List;
import java.util.jar.JarFile;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * The archive of the Airness Maven plugin answers to the rules the plugin holds a consumer's to. The plugin's own tests
 * read the archives of every module before it, and only the modules after it can read its own.
 */
@Tag("repository")
class PluginArchiveTest {

    private static final String PLUGIN = "airness-maven-plugin";
    private static final Path ARCHIVE = Harness.localRepository().resolve("eu/ciechanowiec").resolve(PLUGIN)
        .resolve(Harness.version()).resolve(PLUGIN + '-' + Harness.version() + ".jar");

    @Test
    void answersToTheRulesOfAConsumersArchive() {
        Path target = Harness.repository().resolve(PLUGIN).resolve("target");
        ArtifactContentCheck content = new ArtifactContentCheck(
            ARCHIVE, new ModuleOutput(target.resolve("classes"), target.resolve("test-classes")),
            Harness.repository(), List.of()
        );
        assertEquals(
            List.of(),
            Stream.of(content.findings(), new ArtifactIdentity(ARCHIVE, Harness.version()).findings())
                .flatMap(List::stream).filter(verdict -> !verdict.clean()).map(Findings::report).toList()
        );
    }

    @Test
    @SneakyThrows
    void carriesTheLicenseOfTheSchemaItPacks() {
        try (JarFile jar = new JarFile(ARCHIVE.toFile())) {
            assertTrue(
                jar.stream().map(ZipEntry::getName)
                    .anyMatch("eu/ciechanowiec/airness/azure/pipelines-schema-LICENSE.txt"::equals)
            );
        }
    }
}
