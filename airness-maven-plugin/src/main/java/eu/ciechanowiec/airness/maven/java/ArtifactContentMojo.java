package eu.ciechanowiec.airness.maven.java;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.ModuleOutput;
import eu.ciechanowiec.airness.governance.artifact.ArtifactContentCheck;
import eu.ciechanowiec.airness.governance.artifact.ArtifactIdentity;
import eu.ciechanowiec.airness.governance.artifact.ArtifactLicensing;
import eu.ciechanowiec.airness.governance.artifact.ArtifactNotices;
import eu.ciechanowiec.airness.governance.artifact.ArtifactOverlaps;
import eu.ciechanowiec.airness.maven.AbstractGovernanceMojo;
import eu.ciechanowiec.airness.maven.JarPackaging;
import eu.ciechanowiec.airness.maven.report.EmbeddedGems;
import eu.ciechanowiec.airness.maven.report.GeneratedNotices;
import eu.ciechanowiec.airness.maven.report.ShadeArtifacts;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;
import org.apache.maven.artifact.Artifact;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.plugins.annotations.ResolutionScope;
import org.jspecify.annotations.Nullable;

/**
 * Inspects the completed JAR for content that source-tree checks cannot see.
 *
 * <p>The goal runs at verify rather than at package, because package is where the archive is produced
 * and not where it is finished. Maven merges an inherited plugin ahead of one the project declares, so
 * within the package phase every goal this parent binds runs before every goal the project binds. A
 * project that repackages, through the shade plugin, the assembly plugin, or Spring Boot, therefore had
 * this goal read the thin archive the jar plugin had just written and never the archive that ships. The
 * verify phase is the first point Maven guarantees is past the whole of package, whichever plugin did
 * the repackaging, and Airness cannot know which one a project binds.
 *
 * <p>What is read is the file Maven holds against the project artifact rather than a path assembled
 * from the final name. A repackaging plugin replaces that file, so the artifact is the archive Maven
 * goes on to install and deploy, while the assembled path only happens to name the same file in a build
 * that does not repackage. The assembled path remains the fallback for the goal invoked on its own,
 * where no packaging plugin has run and the project artifact carries no file yet.
 *
 * <p>The archive is also read against the notices {@code third-party-notices} generated: an archive that embeds
 * dependencies carries them, carries none of its dependencies' license files at a generic path, and ships an LGPL
 * dependency only as its own unmodified archive. The Ruby gems the dependencies it ships embed without a license file
 * of their own are each declared by the project, so that those notices name them.
 *
 * <p>The goal requires the runtime dependencies resolved, because those are the archives a packaging plugin
 * can copy into the one that ships, and the check exempts the bytes they supply. Maven hands a goal that
 * requires no resolution an empty set of project artifacts, whether it runs in a lifecycle or on its own,
 * so without the requirement the exemption would compare against nothing and a repackaged archive would
 * answer for its dependencies' own bytes.
 */
@Mojo(
    name = "artifact-content", defaultPhase = LifecyclePhase.VERIFY,
    requiresDependencyResolution = ResolutionScope.RUNTIME, threadSafe = true
)
public final class ArtifactContentMojo extends AbstractGovernanceMojo {

    private static final String ARCHIVE = ".jar";

    @Parameter(defaultValue = "${project.build.directory}/${project.build.finalName}.jar", readonly = true)
    private @Nullable String artifact;

    @Parameter(defaultValue = "${project.build.outputDirectory}", readonly = true)
    private @Nullable String mainOutput;

    @Parameter(defaultValue = "${project.build.testOutputDirectory}", readonly = true)
    private @Nullable String testOutput;

    @Override
    protected boolean applies() {
        return JarPackaging.produced(this.project().getPackaging());
    }

    @Override
    protected List<Findings> findings() {
        Path jar = this.shipped();
        if (!Files.isRegularFile(jar)) {
            return List.of(new Findings("Missing packaged JAR", List.of(jar + " does not exist")));
        }
        ModuleOutput output = new ModuleOutput(Path.of(this.mainOutput()), Path.of(this.testOutput()));
        ArtifactNotices notices = new GeneratedNotices(Path.of(this.project().getBuild().getDirectory()))
            .artifactNotices(this.thirdParty(), ShadeRelocations.of(this.project()));
        return Stream.of(
            new ArtifactContentCheck(jar, output, this.repositoryRoot(), this.vendored()).findings().stream(),
            new ArtifactLicensing(jar, output, notices).findings().stream(),
            new ArtifactIdentity(jar, this.project().getVersion()).findings().stream(),
            new ArtifactOverlaps(jar, output, this.vendored()).findings().stream(),
            EmbeddedGems.findings(this.project(), jar).stream()
        ).flatMap(findings -> findings).toList();
    }

    private Path shipped() {
        return Optional.ofNullable(this.project().getArtifact())
            .map(Artifact::getFile)
            .map(File::toPath)
            .orElseGet(() -> Path.of(this.artifact()));
    }

    // Only what the shade plugin copies supplies bytes to the archive: a dependency its artifact set leaves out
    // supplies none, so a resource of it the archive lacks was left out with it rather than lost to a merge.
    private List<Path> vendored() {
        return archives(ShadeArtifacts.copied(this.project(), this.project().getArtifacts().stream()));
    }

    // A sibling module's archive is the project's own code, which needs no third-party notices.
    private List<Path> thirdParty() {
        String own = this.project().getGroupId();
        return archives(
            this.project().getArtifacts().stream().filter(dependency -> !own.equals(dependency.getGroupId()))
        );
    }

    private static List<Path> archives(Stream<Artifact> artifacts) {
        return artifacts.map(Artifact::getFile)
            .filter(Objects::nonNull)
            .map(File::toPath)
            .filter(archive -> archive.getFileName().toString().endsWith(ARCHIVE))
            .filter(Files::isRegularFile)
            .toList();
    }

    private String artifact() {
        return Objects.requireNonNull(this.artifact, "Maven did not inject the artifact path");
    }

    private String mainOutput() {
        return Objects.requireNonNull(this.mainOutput, "Maven did not inject the main output path");
    }

    private String testOutput() {
        return Objects.requireNonNull(this.testOutput, "Maven did not inject the test output path");
    }
}
