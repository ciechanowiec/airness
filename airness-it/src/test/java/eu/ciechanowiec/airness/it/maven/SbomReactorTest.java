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
class SbomReactorTest {

    private static final String POM = "pom.xml";
    private static final String BOM = "target/bom.json";
    private static final String ARTIFACT = "<artifactId>consumer</artifactId>";

    @Test
    void aReactorWithPlainAndSpringParentsGeneratesEachModuleInventory() {
        assertEquals(0, Run.BUILD.status(), Run.BUILD::toString);
    }

    @Test
    void plainReceivesItsOwnModuleIdentity() {
        assertTrue(Run.PLAIN.fileMatches(BOM, "pkg:maven/org.sample/sbom-plain@9.4.2"), Run.BUILD::toString);
    }

    @Test
    void bootReceivesItsOwnModuleIdentity() {
        assertTrue(Run.BOOT.fileMatches(BOM, "pkg:maven/org.sample/sbom-boot@9.4.2"), Run.BUILD::toString);
    }

    @Test
    void theReactorRootReceivesItsOwnInventory() {
        assertTrue(Run.REACTOR.fileMatches(BOM, "pkg:maven/org.sample/sbom-reactor@9.4.2"), Run.BUILD::toString);
    }

    /**
     * The reactor of two modules, one on the Java parent and one on the Spring Boot parent, and its build, run once,
     * when the first test reaches it.
     */
    private static final class Run {

        private static final Consumer REACTOR = Consumer.copy("sbom-reactor").edit(POM, Run::aggregating);
        private static final Consumer PLAIN = module("plain");
        private static final Consumer BOOT = module("boot").edit(
            POM, pom -> ConsumerSteps.replaceFirst(
                pom, "<artifactId>airness-parent-java</artifactId>",
                "<artifactId>airness-parent-spring-boot</artifactId>"
            )
        );
        private static final Execution BUILD = REACTOR.maven("sbom_reactor_build", "clean", "package", "-DskipTests");

        private static String aggregating(String pom) {
            String root = ConsumerSteps.replaceFirst(
                pom, ARTIFACT, "<artifactId>sbom-reactor</artifactId><packaging>pom</packaging>"
            );
            return ConsumerSteps.replaceFirst(
                root, "<version>9.4.2</version>",
                "<version>9.4.2</version><modules><module>plain</module><module>boot</module></modules>"
            );
        }

        private static Consumer module(String name) {
            return Consumer.copy("sbom-reactor/" + name).edit(
                POM, pom -> ConsumerSteps.replaceFirst(pom, ARTIFACT, "<artifactId>sbom-" + name + "</artifactId>")
            );
        }
    }
}
