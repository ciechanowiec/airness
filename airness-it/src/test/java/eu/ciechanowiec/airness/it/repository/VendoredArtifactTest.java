package eu.ciechanowiec.airness.it.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.RepositoryFixtures;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

// A dependency's own published bytes, which a shade copies into the archive unchanged, are that dependency's to
// answer for. The goal is invoked on its own, as in the neighbouring cases, so the archives it exempts reach it only
// through the dependencies the goal itself requires resolved.
@Tag("repository")
@ResourceLock("repository")
class VendoredArtifactTest {

    private static final String WORKSPACE = """
        vendor workspace metadata
        """;

    @Test
    void theShadeCopiedTheDependencyEntryIntoTheFinishedJar() {
        assertTrue(Run.LISTING.matches("^[.]idea/workspace[.]xml$"), Run.LISTING::toString);
    }

    @Test
    void aDependencyEntryTheShadeCopiedUnchangedIsNotRejected() {
        assertEquals(0, Run.ACCEPT.status(), Run.ACCEPT::toString);
    }

    @Test
    void theVendoredEntryIsNotReportedAsDevelopmentMaterial() {
        assertFalse(
            Run.ACCEPT.matches("Source or development files packaged in the JAR|[.]idea/workspace[.]xml"),
            Run.ACCEPT::toString
        );
    }

    /**
     * The shaded archive's listing and the check every test reads, run once and in this order when the first test
     * reaches them.
     */
    private static final class Run {

        private static final Consumer CONSUMER = vendored(
            RepositoryFixtures.required(
                Consumer.copy("vendored-content").write("vendor/.idea/workspace.xml", WORKSPACE), "vendored_jar",
                "jar", "--create", "--file", "vendor.jar", "-C", "vendor", ".idea/workspace.xml"
            )
        ).edit("pom.xml", RepositoryFixtures.appended("vendored-shade.xml.fixture"))
            .prepare("vendored_build", "--quiet", "jar:jar", "shade:shade@repackage", "-DskipTests");
        private static final Execution LISTING = RepositoryFixtures.listing(
            CONSUMER, "vendored_listing", "target/consumer-9.4.2.jar"
        );
        private static final Execution ACCEPT = CONSUMER.maven("vendored_accept", "airness:artifact-content");

        @SneakyThrows
        private static Consumer vendored(Consumer consumer) {
            RepositoryFixtures.install(
                "vendored_install", consumer.directory().resolve("vendor.jar"), "airness-it-vendored-library"
            );
            return consumer;
        }
    }
}
