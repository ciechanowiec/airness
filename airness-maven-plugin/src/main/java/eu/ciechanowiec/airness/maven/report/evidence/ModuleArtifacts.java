package eu.ciechanowiec.airness.maven.report.evidence;

import eu.ciechanowiec.airness.Justification;
import java.util.Optional;
import java.util.Set;
import lombok.experimental.UtilityClass;
import org.apache.maven.artifact.Artifact;
import org.apache.maven.artifact.resolver.filter.ScopeArtifactFilter;
import org.apache.maven.project.MavenProject;

/**
 * The artifacts a module resolved, and the identity a report names each of them by.
 */
@UtilityClass
public final class ModuleArtifacts {

    /**
     * Every artifact a module resolved, in every scope, whatever filter Maven left on the finished module.
     *
     * @param project the module
     * @return the resolved artifacts
     */
    @Justification(
        "Maven's copy constructor omits retained resolved artifacts. Its clone preserves the checked graph"
            + " so the report can restore a private filter without mutating reactor projects or resolving again."
    )
    @SuppressWarnings("UseOfClone")
    public static Set<Artifact> resolved(MavenProject project) {
        // Maven clears a finished module's filter. Restore the complete view without mutating its model.
        MavenProject view = project.clone();
        view.setArtifactFilter(new ScopeArtifactFilter(Artifact.SCOPE_TEST));
        return Set.copyOf(view.getArtifacts());
    }

    /**
     * The identity a report names an artifact by: its group, artifact, type, classifier when it has one, and
     * version.
     *
     * @param artifact the artifact
     * @return the identity
     */
    public static String identity(Artifact artifact) {
        String classifier = Optional.ofNullable(artifact.getClassifier()).filter(value -> !value.isEmpty())
            .map(value -> ':' + value).orElse("");
        return artifact.getGroupId() + ':' + artifact.getArtifactId() + ':' + artifact.getType() + classifier + ':'
            + artifact.getVersion();
    }
}
