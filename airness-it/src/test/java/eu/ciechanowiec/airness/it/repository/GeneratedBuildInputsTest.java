package eu.ciechanowiec.airness.it.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.Harness;
import eu.ciechanowiec.airness.it.PomEdits;
import eu.ciechanowiec.airness.it.RepositoryFixtures;
import java.nio.file.Files;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

// Java and resources the build generates under a custom build directory are outputs, which a clean build recreates,
// and never inputs a checkout must hold.
@Tag("repository")
@ResourceLock("repository")
class GeneratedBuildInputsTest {

    private static final String EXAMPLE = "src/main/java/org/sample/Example.java";
    private static final String IMPORTED = "package org.sample;\n\nimport org.sample.generated.GeneratedValue;";

    private static final String BUILD_OUTPUT = """

        build-output/
        """;

    @Test
    void cleanBuildsRecreateGeneratedJavaAndResourcesUnderCustomOutput() {
        assertEquals(0, Run.GENERATED.status(), Run.GENERATED::toString);
    }

    @Test
    void theGeneratedJavaInputWasCompiled() {
        assertTrue(
            Files.isRegularFile(
                Run.CONSUMER.directory().resolve("build-output/classes/org/sample/generated/GeneratedValue.class")
            ),
            "generated class missing"
        );
    }

    @Test
    void theGeneratedResourceIsPresentInTheFinishedArchive() {
        assertTrue(Run.LISTING.matches("^generated.txt$"), Run.LISTING::toString);
    }

    /**
     * The build every test reads and the listing of its archive, run once, when the first test reaches them.
     */
    private static final class Run {

        private static final Consumer CONSUMER = RepositoryFixtures.withInputBuild(
            Consumer.copy("generated-build-inputs").edit(".gitignore", ignore -> ignore + BUILD_OUTPUT)
                .copyFrom(Harness.fixture("build-inputs"), ".").edit(
                    EXAMPLE, example -> example.replaceFirst("package org.sample;", IMPORTED)
                        .replaceFirst("return 1;", "return new GeneratedValue().value();")
                ).edit("pom.xml", pom -> PomEdits.declareProperty(pom, "maven-antrun-plugin.version", "3.2.0")),
            RepositoryFixtures.fixture("generated-input-build.xml")
        );
        private static final Execution GENERATED = CONSUMER.maven("inputs_generated", "clean", "verify");
        private static final Execution LISTING = RepositoryFixtures.listing(
            CONSUMER, "inputs_generated_listing", "build-output/consumer-9.4.2.jar"
        );
    }
}
