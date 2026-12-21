package eu.ciechanowiec.airness.it.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.ConsumerSteps;
import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("maven")
@ResourceLock("maven")
class SbomPublicationTest {

    private static final String BOM = "target/bom.json";
    private static final String GOAL = "airness:publication-content";
    private static final String SKIP_TESTS = "-DskipTests";

    @Test
    void pomPublicationNeedsItsInventoryWithoutRequiringJars() {
        assertEquals(0, Run.BUILD.status(), Run.BUILD::toString);
    }

    @Test
    void publicationRejectsLocalPathsInTheInventoryEvenWhenTestsAreSkipped() {
        assertEquals(1, Run.PATH.status(), Run.PATH::toString);
    }

    @Test
    void publicationIdentifiesTheLeakingFile() {
        assertTrue(Run.PATH.matches("bom[.]json"), Run.PATH::toString);
    }

    @Test
    void pomPublicationRejectsAMissingInventory() {
        assertEquals(1, Run.MISSING.status(), Run.MISSING::toString);
    }

    @Test
    void theMissingInventoryIsNamed() {
        assertTrue(Run.MISSING.matches("Missing Maven publication files"), Run.MISSING::toString);
    }

    @Test
    void theMissingFileIsTheInventory() {
        assertTrue(Run.MISSING.matches("target/bom[.]json"), Run.MISSING::toString);
    }

    /**
     * The builds every test reads, each after its change of the inventory, run once, when the first test reaches
     * them.
     */
    private static final class Run {

        private static final Consumer CONSUMER = Consumer.copy("sbom-pom").edit(
            "pom.xml", pom -> ConsumerSteps.replaceFirst(
                pom, "<artifactId>consumer</artifactId>", "<artifactId>sbom-pom</artifactId><packaging>pom</packaging>"
            )
        );
        private static final Execution BUILD = CONSUMER.maven("sbom_pom_build", "package", SKIP_TESTS, GOAL);
        private static final Execution PATH = CONSUMER.write(BOM, "{\"local\":\"" + CONSUMER.directory() + "\"}\n")
            .maven("sbom_pom_path", GOAL, SKIP_TESTS);
        private static final Execution MISSING = CONSUMER.delete(BOM)
            .maven("sbom_pom_missing", GOAL, SKIP_TESTS);
    }
}
