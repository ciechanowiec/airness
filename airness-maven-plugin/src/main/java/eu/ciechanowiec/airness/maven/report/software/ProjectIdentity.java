package eu.ciechanowiec.airness.maven.report.software;

import eu.ciechanowiec.airness.governance.software.SoftwareProject;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;
import org.apache.maven.model.Developer;
import org.apache.maven.model.Organization;
import org.apache.maven.project.MavenProject;
import org.jspecify.annotations.Nullable;

/**
 * Reads who and what a project is from its root project file.
 */
@UtilityClass
final class ProjectIdentity {

    // adocent requires an address beside the owner of a document. The PDF doesn't show it.
    private static final String NO_ADDRESS = "none@example.org";

    static SoftwareProject of(MavenProject top) {
        String name = stated(top.getName()).orElseGet(top::getArtifactId);
        String owner = Optional.ofNullable(top.getOrganization()).map(Organization::getName)
            .flatMap(ProjectIdentity::stated).or(() -> stated(String.join(", ", people(top, Developer::getName))))
            .orElseGet(top::getGroupId);
        return new SoftwareProject(
            name, stated(top.getDescription()).orElse(name), top.getVersion(), owner,
            people(top, Developer::getEmail).stream().findFirst().orElse(NO_ADDRESS)
        );
    }

    private static List<String> people(MavenProject top, Function<Developer, String> fact) {
        return top.getDevelopers().stream().flatMap(developer -> Stream.ofNullable(fact.apply(developer)))
            .filter(text -> !text.isBlank()).collect(Collectors.toUnmodifiableList());
    }

    private static Optional<String> stated(@Nullable String text) {
        return Optional.ofNullable(text).map(String::strip).filter(value -> !value.isEmpty());
    }
}
