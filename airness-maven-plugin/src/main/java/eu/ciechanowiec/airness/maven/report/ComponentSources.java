package eu.ciechanowiec.airness.maven.report;

import eu.ciechanowiec.airness.governance.notices.NoticeComponent;
import eu.ciechanowiec.airness.maven.report.evidence.ModuleArtifacts;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.apache.maven.artifact.Artifact;
import org.apache.maven.plugin.logging.Log;
import org.eclipse.aether.RepositorySystem;
import org.eclipse.aether.RepositorySystemSession;
import org.eclipse.aether.artifact.DefaultArtifact;
import org.eclipse.aether.repository.RemoteRepository;
import org.eclipse.aether.resolution.ArtifactRequest;
import org.eclipse.aether.resolution.ArtifactResolutionException;

/**
 * The published sources of a component, which name its copyright holders when it ships no license file of its own.
 *
 * <p>The sources artifact is resolved as Maven resolves any artifact of the build, from the project's repositories.
 * One that cannot be resolved, as in an offline build, leaves a notice entry saying so and a warning, and never fails
 * the build.
 *
 * @param repositories Maven's artifact resolver
 * @param session      the build's repository session
 * @param remotes      the project's remote repositories
 * @param log          where a component whose source names no copyright holder is reported
 */
record ComponentSources(
    RepositorySystem repositories, RepositorySystemSession session, List<RemoteRepository> remotes, Log log
) {

    ComponentSources {
        remotes = List.copyOf(remotes);
    }

    /**
     * The Maven Central coordinate of a component's sources artifact.
     *
     * @param artifact the component
     * @return the coordinate
     */
    static String coordinate(Artifact artifact) {
        return artifact.getGroupId() + ':' + artifact.getArtifactId() + ":jar:sources:" + artifact.getVersion();
    }

    /**
     * The notice entry naming the copyright lines of a component's source.
     *
     * @param artifact the component
     * @return the one notice entry
     */
    Map<String, String> copyrights(Artifact artifact) {
        return copyrights(artifact, this.resolved(artifact), this.log);
    }

    /**
     * The notice entry that names the copyright lines of a component's source, or says why it names none, which is
     * then also logged as a warning rather than failing the build.
     *
     * @param artifact the component
     * @param sources  its resolved sources archive, empty when it could not be resolved
     * @param log      where the warning goes
     * @return the one notice entry
     */
    static Map<String, String> copyrights(Artifact artifact, Optional<Path> sources, Log log) {
        String coordinate = coordinate(artifact);
        List<String> lines = sources.map(SourceCopyrights::lines).orElse(List.of());
        if (lines.isEmpty()) {
            log.warn(
                ModuleArtifacts.identity(artifact) + " carries no license file, and "
                    + sources.map(_ -> "its sources state no copyright line")
                        .orElse("its sources artifact " + coordinate + " could not be resolved")
                    + ", so its notices name no copyright holder"
            );
        }
        return Map.of(NoticeComponent.SOURCE_COPYRIGHTS, SourceCopyrights.text(coordinate, sources.isPresent(), lines));
    }

    private Optional<Path> resolved(Artifact artifact) {
        ArtifactRequest request = new ArtifactRequest(
            new DefaultArtifact(
                artifact.getGroupId(), artifact.getArtifactId(), "sources", "jar", artifact.getVersion()
            ), this.remotes, null
        );
        try {
            return Optional.ofNullable(
                this.repositories.resolveArtifact(this.session, request).getArtifact().getPath()
            );
        } catch (ArtifactResolutionException _) {
            return Optional.empty();
        }
    }
}
