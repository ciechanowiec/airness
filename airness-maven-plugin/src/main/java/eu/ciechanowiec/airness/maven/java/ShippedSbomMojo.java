package eu.ciechanowiec.airness.maven.java;

import eu.ciechanowiec.airness.maven.JarPackaging;
import eu.ciechanowiec.airness.maven.RepositoryProjects;
import eu.ciechanowiec.airness.maven.shipped.ShippedSbomFile;
import eu.ciechanowiec.airness.maven.shipped.SiblingModules;
import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import javax.inject.Inject;
import org.apache.maven.artifact.Artifact;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.plugins.annotations.ResolutionScope;
import org.apache.maven.project.MavenProject;
import org.apache.maven.project.ProjectBuilder;
import org.jspecify.annotations.Nullable;

/**
 * Makes the SBOM of a module describe what its product ships.
 *
 * <p>The CycloneDX Maven plugin writes {@code bom.json} at package from the dependency graph. Every component the
 * module's third-party notices name that the graph does not know is added: the npm packages its node projects ship,
 * with what each requires, and the files whose provenance it or a sibling module declares. In a module whose JAR
 * embeds its dependencies, a dependency the archive leaves out is marked {@code excluded}, and the Ruby gems and the
 * archives in a Maven repository's layout that the shipped dependencies carry inside the archive are listed, each a
 * dependency of the one that carries it and each nested archive under the licenses its published POM declares, which
 * Maven's model builder reads.
 *
 * <p>The goal runs at verify for the reason {@link ArtifactContentMojo} gives: within package every goal a parent
 * binds runs before every goal the project binds, so only verify sees the archive a shade or another repackaging
 * plugin finished, and the file read is the one Maven holds against the project artifact. Like the SBOM it rewrites,
 * it runs whatever {@code skipTests} says, because it writes what is published rather than judging anything. Such a
 * build can leave no npm inventory or one of another lockfile, and then the goal fails: an SBOM that leaves the npm
 * packages out would be installed and deployed as if the product shipped none.
 *
 * <p>The goal requires the runtime dependencies resolved, because those are what a repackaging plugin can copy into
 * the archive. A dependency of provided scope is not among them, so it is marked excluded.
 */
@Mojo(
    name = "shipped-sbom", defaultPhase = LifecyclePhase.VERIFY,
    requiresDependencyResolution = ResolutionScope.RUNTIME, threadSafe = true
)
public final class ShippedSbomMojo extends AbstractMojo {

    private final ProjectBuilder builder;

    @Parameter(defaultValue = "${project}", readonly = true, required = true)
    private @Nullable MavenProject project;

    @Parameter(defaultValue = "${session}", readonly = true, required = true)
    private @Nullable MavenSession session;

    @Parameter(defaultValue = "${project.build.directory}/${project.build.finalName}.jar", readonly = true)
    private @Nullable String artifact;

    /**
     * Uses Maven's model builder, which reads the published POM of an archive a dependency nests.
     *
     * @param builder the Maven project builder
     */
    @Inject
    public ShippedSbomMojo(ProjectBuilder builder) {
        this.builder = builder;
    }

    @Override
    public void execute() throws MojoFailureException {
        MavenProject module = Objects.requireNonNull(this.project, "Maven did not inject the current project");
        if (RepositoryProjects.harnessParent(module)) {
            return;
        }
        MavenSession current = Objects.requireNonNull(this.session, "Maven did not inject the current session");
        List<String> unusable = SiblingModules.unusable(module, current.getProjects());
        if (!unusable.isEmpty()) {
            throw new MojoFailureException(
                "The SBOM would leave out the npm packages the product ships: " + String.join(", ", unusable)
                    + ". Run the build without -DskipTests, or stop it at package, which publishes nothing."
            );
        }
        Optional<Path> finished = JarPackaging.produced(module.getPackaging())
            ? Optional.of(this.finished(module)) : Optional.empty();
        ShippedSbomFile.rewrite(module, finished, this.builder, current.getProjectBuildingRequest())
            .ifPresent(this.getLog()::info);
    }

    private Path finished(MavenProject module) {
        return Optional.ofNullable(module.getArtifact()).map(Artifact::getFile).map(File::toPath)
            .orElseGet(() -> Path.of(Objects.requireNonNull(this.artifact, "Maven did not inject the artifact path")));
    }
}
