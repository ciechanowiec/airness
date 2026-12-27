package eu.ciechanowiec.airness.maven.java;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.ModuleOutput;
import eu.ciechanowiec.airness.governance.artifact.ArtifactContentCheck;
import eu.ciechanowiec.airness.governance.artifact.ArtifactIdentity;
import eu.ciechanowiec.airness.governance.artifact.ArtifactLicensing;
import eu.ciechanowiec.airness.governance.artifact.ArtifactNotices;
import eu.ciechanowiec.airness.governance.artifact.ArtifactOverlaps;
import eu.ciechanowiec.airness.governance.artifact.DeclaredContent;
import eu.ciechanowiec.airness.governance.artifact.NestedLibraries;
import eu.ciechanowiec.airness.maven.AbstractGovernanceMojo;
import eu.ciechanowiec.airness.maven.JarPackaging;
import eu.ciechanowiec.airness.maven.shipped.EmbeddedGems;
import eu.ciechanowiec.airness.maven.shipped.GeneratedNotices;
import eu.ciechanowiec.airness.maven.shipped.PackagedNotices;
import eu.ciechanowiec.airness.maven.shipped.ShadeArtifacts;
import eu.ciechanowiec.airness.maven.shipped.ShippedSbomFile;
import eu.ciechanowiec.airness.maven.shipped.SiblingModules;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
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
 * <p>Every other JAR the module attaches ships as well, such as a shaded one under a classifier, so each is held to the
 * same rules. The sources and Javadoc archives are left to {@code publication-content}, since they hold what these
 * rules refuse, and a test archive is held to the rules that do not refuse test output.
 *
 * <p>The archive is also read against the notices {@code third-party-notices} generated: an archive that embeds
 * dependencies carries them, carries none of its dependencies' license files at a generic path, and ships an LGPL
 * dependency only as its own unmodified archive. The Ruby gems the dependencies it ships embed without a license file
 * of their own are each declared by the project, so that those notices name them. The third-party files the archive
 * packs itself travel with their declarations and are named too, and an executable archive nests no library the
 * application runs without.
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
        List<AttachedArchives.Archive> attached = AttachedArchives.of(this.project().getAttachedArtifacts());
        Stream<Findings> verdicts = attached.stream().flatMap(
            archive -> this.archive(archive.file(), Optional.of(archive)).map(
                verdict -> new Findings(verdict.headline() + " in " + archive.file().getFileName(), verdict.offences())
            )
        );
        List<Path> finished = Stream.concat(Stream.of(jar), attached.stream().map(AttachedArchives.Archive::file))
            .toList();
        return Stream.of(
            this.archive(jar, Optional.empty()), verdicts, EmbeddedGems.findings(this.project(), finished).stream()
        ).flatMap(Function.identity()).toList();
    }

    // The test output a test archive holds is what it is for, so it is read as the module's own output there.
    private Stream<Findings> archive(Path jar, Optional<AttachedArchives.Archive> attached) {
        boolean tests = attached.filter(AttachedArchives.Archive::tests).isPresent();
        Path main = Path.of(this.mainOutput());
        Path test = Path.of(this.testOutput());
        ModuleOutput output = tests ? new ModuleOutput(test, main.resolveSibling("no-test-output"))
            : new ModuleOutput(main, test);
        Path build = Path.of(this.project().getBuild().getDirectory());
        ArtifactNotices notices = new GeneratedNotices(build)
            .artifactNotices(this.thirdParty(), ShadeRelocations.of(this.project()));
        List<Path> resolved = archives(this.project().getArtifacts().stream());
        return Stream.of(
            new ArtifactContentCheck(jar, output, this.repositoryRoot(), this.vendored()).findings().stream(),
            new ArtifactLicensing(jar, output, notices).findings().stream(),
            new ArtifactIdentity(jar, this.project().getVersion()).findings().stream(),
            new ArtifactOverlaps(jar, output, this.vendored()).findings().stream(),
            new NestedLibraries(jar, resolved, ShippedSbomFile.excluded(build)).findings().stream(),
            tests ? Stream.<Findings>empty() : new DeclaredContent(
                new DeclaredContent.Archives(
                    jar, archives(SiblingModules.of(this.project()).stream()), this.thirdParty()
                ), PackagedNotices.declared(this.project(), main), attached.isPresent()
            ).findings().stream()
        ).flatMap(Function.identity());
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
