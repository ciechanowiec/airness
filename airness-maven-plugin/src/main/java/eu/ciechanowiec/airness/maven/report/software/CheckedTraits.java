package eu.ciechanowiec.airness.maven.report.software;

import com.fasterxml.jackson.databind.JsonNode;
import eu.ciechanowiec.airness.governance.software.SoftwareEvidence;
import eu.ciechanowiec.airness.maven.npm.NpmEvidence;
import eu.ciechanowiec.airness.maven.report.evidence.ReportJson;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;
import org.apache.maven.project.MavenProject;

/**
 * Finds out which checks ran for this project alone, from the results its gates wrote and from what its parent
 * declares.
 */
@UtilityClass
final class CheckedTraits {

    // A stack's parent declares here what its own gates check. A project can't, because the harness refuses the name.
    private static final String DECLARED = "airness.report.traits";

    static Set<SoftwareEvidence.Trait> of(Collection<MavenProject> projects) {
        Stream<SoftwareEvidence.Trait> declared = projects.stream()
            .map(project -> project.getProperties().getProperty(DECLARED, ""))
            .flatMap(names -> Stream.of(names.split(",", -1))).map(String::strip).filter(name -> !name.isEmpty())
            .map(name -> SoftwareEvidence.Trait.valueOf(name.toUpperCase(Locale.ROOT)));
        Stream<SoftwareEvidence.Trait> gates = projects.stream()
            .flatMap(project -> NpmEvidence.of(project).stream()).map(NpmEvidence::results).flatMap(CheckedTraits::ran);
        return Stream.concat(declared, gates).collect(Collectors.toUnmodifiableSet());
    }

    private static Stream<SoftwareEvidence.Trait> ran(Path results) {
        return Stream.concat(
            used(results.resolve("e2e.json"), "/playwright") ? Stream.of(SoftwareEvidence.Trait.BROWSER)
                : Stream.empty(),
            used(results.resolve("image.json"), "/nuclei") ? Stream.of(SoftwareEvidence.Trait.PROBED) : Stream.empty()
        );
    }

    private static boolean used(Path result, String tool) {
        if (!Files.isRegularFile(result)) {
            return false;
        }
        JsonNode document = ReportJson.read(result);
        return "passed".equals(document.path("status").asText())
            && document.path("tools").valueStream().anyMatch(name -> name.asText().contains(tool));
    }
}
