package eu.ciechanowiec.airness.maven.shipped;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.maven.AbstractGovernanceMojo;
import eu.ciechanowiec.airness.maven.npm.NpmEvidence;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;
import javax.inject.Inject;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.plugins.annotations.ResolutionScope;
import org.apache.maven.project.ProjectBuilder;
import org.eclipse.aether.RepositorySystem;
import org.jspecify.annotations.Nullable;

/**
 * Holds the npm packages a built Next.js application ships inside other packages to the license policy, and names them
 * in the third-party notices.
 *
 * <p>Next.js carries copies of many libraries, and only the production build tells which of them the application ships:
 * the ones it kept and the ones it merged into its bundles. The {@code build} gate lists them at
 * {@code post-integration-test}, long after {@code third-party-notices} wrote the notices, so this goal runs right
 * after that gate. It judges them as {@code npm-dependencies} judges every other npm package, writes the notices and
 * the components file again with them, and copies the notices into every standalone output, from where a container
 * image takes them. The SBOM, which is completed at {@code verify}, reads the same components file.
 *
 * <p>It also fails on a package of the standalone output that only a development dependency brings, because no notice
 * names it.
 *
 * <p>An archive the module packed before keeps the notices it was packed with, which the check of its content goes on
 * comparing, since a Next.js build is no part of it.
 */
@Mojo(
    name = "shipped-packages", defaultPhase = LifecyclePhase.POST_INTEGRATION_TEST,
    requiresDependencyResolution = ResolutionScope.RUNTIME, threadSafe = true
)
public final class ShippedPackagesMojo extends AbstractGovernanceMojo {

    private final ProjectBuilder builder;
    private final RepositorySystem repositories;

    @Parameter(defaultValue = "${project.build.outputDirectory}", readonly = true, required = true)
    private @Nullable String mainOutput;

    /**
     * Reads supplier POMs with Maven's effective model builder and resolves the sources of a component whose
     * copyright only its source states.
     *
     * @param builder      Maven model builder
     * @param repositories Maven's artifact resolver
     */
    @Inject
    public ShippedPackagesMojo(ProjectBuilder builder, RepositorySystem repositories) {
        this.builder = builder;
        this.repositories = repositories;
    }

    @Override
    protected boolean applies() {
        return NpmEvidence.built(this.project());
    }

    @Override
    protected List<Findings> findings() {
        Path output = Path.of(Objects.requireNonNull(this.mainOutput, "Maven did not inject the main output path"));
        GeneratedNotices generated = new GeneratedNotices(Path.of(this.project().getBuild().getDirectory()));
        generated.keepPacked();
        MavenSession current = this.session();
        new NoticesGeneration(
            new MavenLicenseMetadata(this.builder, current.getProjectBuildingRequest()),
            ComponentSources.of(this.repositories, current, this.getLog()), current.getProjects(), this.getLog()
        ).generate(this.project(), output, false);
        generated.carry(NpmEvidence.outputs(this.project()));
        return Stream.concat(
            NpmEvidence.licenses(this.project()).stream(), NpmEvidence.traced(this.project()).stream()
        ).toList();
    }
}
