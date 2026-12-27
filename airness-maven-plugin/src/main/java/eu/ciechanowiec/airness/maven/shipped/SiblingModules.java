package eu.ciechanowiec.airness.maven.shipped;

import eu.ciechanowiec.airness.maven.npm.NpmEvidence;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;
import org.apache.maven.artifact.Artifact;
import org.apache.maven.project.MavenProject;

/**
 * The modules of the project's own group inside a module's product, which bring third-party components of their own.
 */
@UtilityClass
public final class SiblingModules {

    /**
     * The sibling modules a module's product ships.
     *
     * @param module the module, with its runtime dependencies resolved
     * @return their artifacts, in the order Maven resolved them
     */
    public static List<Artifact> of(MavenProject module) {
        return ShadeArtifacts.shipped(module, module.getArtifacts())
            .filter(artifact -> artifact.getGroupId().equals(module.getGroupId())).toList();
    }

    /**
     * The project of a sibling that the build holds.
     *
     * @param sibling the sibling's artifact
     * @param reactor the modules the build holds
     * @return the project, empty when the sibling was resolved from a repository
     */
    static Optional<MavenProject> built(Artifact sibling, List<MavenProject> reactor) {
        return reactor.stream().filter(
            project -> project.getGroupId().equals(sibling.getGroupId())
                && project.getArtifactId().equals(sibling.getArtifactId())
                && project.getVersion().equals(sibling.getBaseVersion())
        ).findFirst();
    }

    /**
     * Why the npm inventories of a module and of the siblings inside its product do not say what it ships.
     *
     * @param module  the module, with its runtime dependencies resolved
     * @param reactor the modules the build holds
     * @return one reason per node project
     */
    public static List<String> unusable(MavenProject module, List<MavenProject> reactor) {
        Stream<MavenProject> siblings = of(module).stream().flatMap(sibling -> built(sibling, reactor).stream());
        return Stream.concat(Stream.of(module), siblings).flatMap(each -> NpmEvidence.unusable(each).stream())
            .distinct().toList();
    }
}
