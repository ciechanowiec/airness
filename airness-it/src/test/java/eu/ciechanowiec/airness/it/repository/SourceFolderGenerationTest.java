package eu.ciechanowiec.airness.it.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.PomEdits;
import eu.ciechanowiec.airness.it.RepositoryFixtures;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

// A file the build generates into an ignored path of a source folder is an input no checkout holds.
@Tag("repository")
@ResourceLock("repository")
class SourceFolderGenerationTest {

    @Test
    void generationIntoIgnoredSourceFoldersIsRefused() {
        assertEquals(1, Run.GENERATED.status(), Run.GENERATED::toString);
    }

    @Test
    void theNewIgnoredInputIsNamed() {
        assertTrue(Run.GENERATED.matches("src/main/resources/build/late[.]txt"), Run.GENERATED::toString);
    }

    /**
     * The build every test reads, run once, when the first test reaches it.
     */
    private static final class Run {

        private static final Consumer CONSUMER = RepositoryFixtures.withInputBuild(
            Consumer.copy("source-folder-generation"), RepositoryFixtures.fixture("source-folder-input-build.xml")
        ).edit("pom.xml", pom -> PomEdits.declareProperty(pom, "maven-antrun-plugin.version", "3.2.0"));
        private static final Execution GENERATED = CONSUMER.maven("inputs_source_generated", "process-resources");
    }
}
