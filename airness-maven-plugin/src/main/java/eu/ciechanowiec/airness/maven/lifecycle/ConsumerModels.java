package eu.ciechanowiec.airness.maven.lifecycle;

import eu.ciechanowiec.airness.governance.maven.DocumentLint;
import eu.ciechanowiec.airness.governance.maven.ManagedVersions;
import eu.ciechanowiec.airness.governance.maven.MavenModelPolicy;
import eu.ciechanowiec.airness.governance.maven.VersionReferences;
import eu.ciechanowiec.airness.maven.AirnessCoordinates;
import eu.ciechanowiec.airness.maven.LocalRepository;
import eu.ciechanowiec.airness.maven.OncePerSession;
import eu.ciechanowiec.airness.maven.RepositoryProjects;
import eu.ciechanowiec.airness.maven.SnapshotVersions;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;
import org.apache.maven.model.Plugin;
import org.apache.maven.model.PluginExecution;
import org.apache.maven.project.MavenProject;
import org.eclipse.aether.SessionData;

/**
 * Raw consumer models up to the trusted Airness parent, including parents outside the reactor.
 */
@UtilityClass
final class ConsumerModels {

    static List<String> problems(MavenProject project, SessionData data, LocalRepository repository) {
        List<Map.Entry<Path, MavenProject>> lineage = Stream.iterate(project, Objects::nonNull, MavenProject::getParent)
            .takeWhile(parent -> !RepositoryProjects.harnessParent(parent))
            .map(parent -> Map.entry(pom(parent, repository), parent))
            .toList();
        return IntStream.range(0, lineage.size())
            .filter(index -> firstRun(data, lineage.get(index).getKey()))
            .boxed()
            .flatMap(index -> pomProblems(lineage.subList(index, lineage.size())))
            .toList();
    }

    /**
     * The version properties a pom may read: those it declares and those its own poms above it declare, read
     * up to the Airness parent and not beyond it, since a property only an Airness pom declares versions the
     * harness's own build.
     *
     * @param lineage the pom first, then the project's own poms above it
     * @return the declared property names
     */
    private static Set<String> declared(List<Map.Entry<Path, MavenProject>> lineage) {
        return lineage.stream()
            .flatMap(model -> VersionReferences.declaredProperties(model.getKey()).stream())
            .collect(Collectors.toUnmodifiableSet());
    }

    /**
     * The ids of the Airness plugin executions a project inherits, bound or only managed, which a declaration
     * of its own must not reuse.
     *
     * @param project the project
     * @return the execution ids its parent's effective model carries
     */
    static Set<String> inherited(MavenProject project) {
        return Optional.ofNullable(project.getParent()).stream()
            .flatMap(ConsumerModels::plugins)
            .filter(AirnessCoordinates::isPlugin)
            .flatMap(plugin -> plugin.getExecutions().stream())
            .map(PluginExecution::getId)
            .collect(Collectors.toUnmodifiableSet());
    }

    private static boolean firstRun(SessionData data, Path pom) {
        return OncePerSession.firstRun(data, ConsumerModels.class, pom.toString());
    }

    private static Path pom(MavenProject project, LocalRepository repository) {
        return VersionCoordinates.rawPom(project, repository).toAbsolutePath().normalize();
    }

    private static Stream<Plugin> plugins(MavenProject project) {
        Stream<Plugin> managed = Optional.ofNullable(project.getPluginManagement()).stream()
            .flatMap(management -> management.getPlugins().stream());
        return Stream.concat(project.getBuildPlugins().stream(), managed);
    }

    /*
     * The harness's own version is read off the Airness parent, since the project's effective model already holds
     * the one the project chose.
     */
    private static List<String> documentLint(Path pom, MavenProject project) {
        return Stream.iterate(project, Objects::nonNull, MavenProject::getParent)
            .filter(RepositoryProjects::harnessParent)
            .findFirst()
            .map(harness -> harness.getProperties().getProperty(DocumentLint.VERSION))
            .map(pinned -> DocumentLint.problems(pom, pinned, SnapshotVersions.snapshot(project.getVersion())))
            .orElse(List.of());
    }

    private static Stream<String> pomProblems(List<Map.Entry<Path, MavenProject>> lineage) {
        Path pom = lineage.getFirst().getKey();
        return Stream.of(
            ManagedVersions.problems(pom, inherited(lineage.getFirst().getValue())),
            MavenModelPolicy.problems(pom),
            VersionReferences.problems(pom, declared(lineage)),
            documentLint(pom, lineage.getFirst().getValue())
        ).flatMap(List::stream)
            .map(problem -> pom + ": " + problem);
    }
}
