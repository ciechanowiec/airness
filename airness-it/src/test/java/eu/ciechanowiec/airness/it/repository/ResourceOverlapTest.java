package eu.ciechanowiec.airness.it.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.ConsumerSteps;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.RepositoryFixtures;
import java.util.List;
import java.util.Optional;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

// Two dependencies that carry one resource with different bytes. The shade keeps the copy it reads first and only
// warns, so the archive check names the dropped copy, and a transformer that merges both passes. A manifest without
// the product's identity is refused by the same check.
@Tag("repository")
@ResourceLock("repository")
class ResourceOverlapTest {

    private static final String ARTIFACT_CONTENT = "airness:artifact-content";
    private static final String QUIET = "--quiet";
    private static final String JAR = "jar:jar";
    private static final String SHADE = "shade:shade@repackage";
    private static final String SKIP_TESTS = "-DskipTests";
    private static final String REDUCED_POM = "<createDependencyReducedPom>false</createDependencyReducedPom>";

    // A dependency the shade's artifact set leaves out supplies no copy, so there is nothing to lose.
    private static final String ARTIFACT_SET = "$0<artifactSet><excludes>"
        + "<exclude>org.sample:airness-it-overlap-second</exclude></excludes></artifactSet>";

    private static final String APPENDING = "$0<transformer implementation="
        + "\"org.apache.maven.plugins.shade.resource.AppendingTransformer\">"
        + "<resource>config/defaults.properties</resource></transformer>";

    private static final String UNNAMED_JAR = "$0<plugin><groupId>org.apache.maven.plugins</groupId>"
        + "<artifactId>maven-jar-plugin</artifactId><configuration><archive><manifest>"
        + "<addDefaultImplementationEntries>false</addDefaultImplementationEntries>"
        + "</manifest></archive></configuration></plugin>";

    // The SBOM of the finished archive marks the left-out dependency excluded and keeps the shipped one required.
    private static final String SCOPES = """
        import json
        import sys

        with open(sys.argv[1], encoding="utf-8") as bom:
            scopes = {component["name"]: component.get("scope") for component in json.load(bom)["components"]}
        sys.exit(0 if scopes.get("airness-it-overlap-second") == "excluded"
                 and scopes.get("airness-it-overlap-first") == "required" else 1)
        """;

    @Test
    void aResourceOfWhichTheShadeKeptOneOfTwoDifferentCopiesIsRefused() {
        assertEquals(1, Run.KEPT.status(), Run.KEPT::toString);
    }

    @Test
    void theRefusalNamesTheResourceAndTheDroppedCopy() {
        assertTrue(
            Run.KEPT.matches(
                "config/defaults[.]properties: the archive keeps the copy of .* and drops the different one of"
            ),
            Run.KEPT::toString
        );
    }

    @Test
    void aDependencyTheArtifactSetLeavesOutIsNotReportedAsDropped() {
        assertEquals(0, Run.EXCLUDED.status(), Run.EXCLUDED::toString);
    }

    @Test
    void theLeftOutDependencyIsNotNamedAsADroppedCopy() {
        assertFalse(Run.EXCLUDED.matches("airness-it-overlap-second"), Run.EXCLUDED::toString);
    }

    @Test
    void theShippedSbomOfAShadedArchiveIsWritten() {
        assertEquals(0, Run.SBOM.status(), Run.SBOM::toString);
    }

    @Test
    void aDependencyTheArtifactSetLeavesOutIsExcluded() {
        assertTrue(
            ConsumerSteps.anyLineMatches(Run.BOM, "\"scope\" : \"excluded\""),
            "target/bom.json did not match /\"scope\" : \"excluded\"/"
        );
    }

    @Test
    void onlyTheDependencyTheArtifactSetLeavesOutIsMarkedExcluded() {
        assertEquals(0, Run.BOM_SCOPES.status(), Run.BOM_SCOPES::toString);
    }

    @Test
    void aResourceATransformerMergedFromBothCopiesIsAccepted() {
        assertEquals(0, Run.MERGED.status(), Run.MERGED::toString);
    }

    @Test
    void aManifestThatDoesNotNameTheProductIsRefused() {
        assertEquals(1, Run.UNNAMED.status(), Run.UNNAMED::toString);
    }

    @Test
    void theRefusalNamesTheMissingIdentityLine() {
        assertTrue(Run.UNNAMED.matches("Implementation-Title is missing"), Run.UNNAMED::toString);
    }

    /**
     * The builds every test reads, each on what the one before it left, with the SBOM as the SBOM build wrote it, run
     * once and in this order when the first test reaches them.
     */
    private static final class Run {

        private static final Consumer CONSUMER = part(
            part(Consumer.copy("resource-overlap"), "first", "red"), "second", "blue"
        ).edit("pom.xml", RepositoryFixtures.appended("overlap-shade.xml.fixture"))
            .prepare("overlap_build", QUIET, JAR, SHADE, SKIP_TESTS);
        private static final Execution KEPT = CONSUMER.maven("overlap_kept", ARTIFACT_CONTENT);
        private static final Execution EXCLUDED = CONSUMER
            .edit("pom.xml", pom -> pom.replaceFirst(REDUCED_POM, ARTIFACT_SET))
            .prepare("overlap_excluded_build", QUIET, JAR, SHADE, SKIP_TESTS)
            .maven("overlap_excluded", ARTIFACT_CONTENT);
        private static final Execution SBOM = CONSUMER.maven(
            "overlap_sbom", "cyclonedx:makeBom@airness-sbom", "airness:shipped-sbom"
        );
        private static final Optional<String> BOM = CONSUMER.read("target/bom.json");
        private static final Execution BOM_SCOPES = CONSUMER.run(
            "overlap_sbom_scopes", List.of("python3", "-c", SCOPES, "target/bom.json")
        );
        private static final Execution MERGED = CONSUMER
            .edit("pom.xml", pom -> pom.replaceFirst("(?s)<artifactSet>.*?</artifactSet>", ""))
            .edit("pom.xml", pom -> pom.replaceFirst("<transformers>", APPENDING))
            .prepare("overlap_merged_build", QUIET, JAR, SHADE, SKIP_TESTS)
            .maven("overlap_merged", ARTIFACT_CONTENT);
        private static final Execution UNNAMED = CONSUMER
            .edit("pom.xml", pom -> pom.replaceFirst("<plugins>", UNNAMED_JAR))
            .prepare("overlap_unnamed_build", QUIET, JAR, SHADE, SKIP_TESTS)
            .maven("overlap_unnamed", ARTIFACT_CONTENT);

        // Each dependency is a library of its own that carries config/defaults.properties with a colour of its own.
        @SneakyThrows
        private static Consumer part(Consumer consumer, String name, String colour) {
            consumer.write(name + "/config/defaults.properties", "colour=" + colour + "\n");
            RepositoryFixtures.required(
                consumer, "overlap_jar_" + name, "jar", "--create", "--file", name + ".jar", "-C", name,
                "config/defaults.properties"
            );
            RepositoryFixtures.install(
                "overlap_install_" + name, consumer.directory().resolve(name + ".jar"), "airness-it-overlap-" + name
            );
            return consumer;
        }
    }
}
