package eu.ciechanowiec.airness.it.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.RepositoryFixtures;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

// Development metadata packaged in the finished archive is refused, also when a repackaging step put it there.
@Tag("repository")
@ResourceLock("repository")
class ArtifactContentTest {

    private static final String DEVELOPMENT_FILES = "Source or development files packaged in the JAR";

    private static final String WORKSPACE = """
        local workspace metadata
        """;

    @Test
    void developmentMetadataInTheFinishedJarIsRejected() {
        assertEquals(1, Run.REJECT.status(), Run.REJECT::toString);
    }

    @Test
    void thePackagedPathIsNamedPrecisely() {
        assertTrue(Run.REJECT.matches(DEVELOPMENT_FILES + "|[.]idea/workspace[.]xml"), Run.REJECT::toString);
    }

    @Test
    void reportOnlyPermitsInspectionOfTheRepackagedArchive() {
        assertEquals(0, Run.REPACKAGED.status(), Run.REPACKAGED::toString);
    }

    @Test
    void theFinalRepackagedArchiveIsTheOneInspected() {
        assertTrue(Run.REPACKAGED.matches(DEVELOPMENT_FILES), Run.REPACKAGED::toString);
    }

    /**
     * The builds every test reads, each of a consumer of its own, run once when the first test reaches them.
     */
    private static final class Run {

        private static final Execution REJECT = Consumer.copy("artifact-content")
            .write("src/main/resources/.idea/workspace.xml", WORKSPACE)
            .prepare("artifact_build", "--quiet", "resources:resources", "jar:jar", "-DskipTests")
            .maven("artifact_reject", "airness:artifact-content");
        private static final Execution REPACKAGED = Consumer.copy("repackaged-content")
            .write("packaging/workspace.xml", WORKSPACE)
            .edit("pom.xml", RepositoryFixtures.appended("repackaged-shade.xml.fixture"))
            .maven("artifact_repackaged", "clean", "verify", "-Dairness.enforce=false");
    }
}
