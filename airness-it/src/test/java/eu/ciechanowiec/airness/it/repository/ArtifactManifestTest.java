package eu.ciechanowiec.airness.it.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.RepositoryFixtures;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

// A versioned class that reaches the archive after its manifest was written. The plugin that packages an ordinary
// archive declares a versioned class it can see, so the defect belongs to repackaging: a shade writes a manifest of
// its own and says nothing about the versioned classes it copied in, and a runtime then reads none of them.
@Tag("repository")
@ResourceLock("repository")
class ArtifactManifestTest {

    private static final String BYTECODE = """
        bytecode
        """;

    @Test
    void anUndeclaredVersionedClassIsRejected() {
        assertEquals(1, Run.REJECT.status(), Run.REJECT::toString);
    }

    @Test
    void theUndeclaredVersionedClassIsNamedPrecisely() {
        assertTrue(
            Run.REJECT.matches(
                "Versioned classes the manifest does not declare|META-INF/versions/17/org/sample/Versioned[.]class"
            ),
            Run.REJECT::toString
        );
    }

    /**
     * The build every test reads, run once, when the first test reaches it.
     */
    private static final class Run {

        private static final Execution REJECT = Consumer.copy("artifact-manifest")
            .write("packaging/Versioned.class", BYTECODE)
            .edit("pom.xml", RepositoryFixtures.appended("manifest-shade.xml.fixture"))
            .prepare("manifest_build", "--quiet", "clean", "package", "-DskipTests", "-Dairness.enforce=false")
            .maven("manifest_reject", "airness:artifact-content");
    }
}
