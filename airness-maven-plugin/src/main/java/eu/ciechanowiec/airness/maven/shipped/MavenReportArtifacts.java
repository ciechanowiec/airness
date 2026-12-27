package eu.ciechanowiec.airness.maven.shipped;

import eu.ciechanowiec.airness.governance.report.ReportPackage;
import eu.ciechanowiec.airness.governance.report.ReportUse;
import eu.ciechanowiec.airness.maven.JarPackaging;
import eu.ciechanowiec.airness.maven.report.evidence.ModuleArtifacts;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.maven.artifact.Artifact;
import org.apache.maven.project.DefaultProjectBuildingRequest;
import org.apache.maven.project.MavenProject;
import org.apache.maven.project.ProjectBuilder;
import org.apache.maven.project.ProjectBuildingRequest;

/**
 * Resolves published POM license declarations through Maven's own effective model builder.
 *
 * @param builder Maven model builder
 * @param request active Maven model-building settings
 */
public record MavenReportArtifacts(ProjectBuilder builder, ProjectBuildingRequest request) {

    // The scopes of the dependencies a repackaging plugin can copy into the archive.
    private static final Set<String> RUNTIME = Set.of("compile", "runtime");

    /**
     * The model-building settings.
     *
     * @return a copy, so no reader changes the settings this reads with
     */
    @Override
    public ProjectBuildingRequest request() {
        return new DefaultProjectBuildingRequest(this.request);
    }

    /**
     * The report entry of a build tool.
     *
     * @param artifact the tool's artifact
     * @param module   the module whose build uses it
     * @return the entry
     */
    public ReportPackage tool(Artifact artifact, String module) {
        List<String> licenses = new MavenLicenseMetadata(this.builder, this.request).declarations(artifact);
        Optional<LicenseMetadata> metadata = MavenLicenseMetadata.verified(artifact, licenses);
        return new ReportPackage(
            ModuleArtifacts.identity(artifact), metadata.map(entry -> List.of(entry.license())).orElse(licenses),
            List.of(new ReportUse(module, ReportUse.BUILD, "Transitive")),
            metadata.map(LicenseMetadata::notices).orElse(Map.of())
        );
    }

    /**
     * The report entries of a module's third-party dependencies.
     *
     * @param project  the module
     * @param licenses the licenses the license check read, by group, artifact and version
     * @return one entry per dependency outside the project's own group
     */
    public static List<ReportPackage> dependencies(MavenProject project, Map<String, List<String>> licenses) {
        Set<Artifact> artifacts = ModuleArtifacts.resolved(project);
        Set<Artifact> shipped = Set.copyOf(shipped(project));
        Set<String> coordinates = artifacts.stream().map(MavenReportArtifacts::gav)
            .collect(Collectors.toUnmodifiableSet());
        List<String> absent = licenses.keySet().stream().filter(coordinate -> !coordinates.contains(coordinate))
            .sorted().toList();
        if (!absent.isEmpty()) {
            throw new IllegalStateException("Resolved model omitted licensed dependencies: " + absent);
        }
        // The project's own artifacts are not third-party, so the license check leaves its group out of the
        // inventory, and the report leaves them out alike: a sibling module states the root pom's license.
        return artifacts.stream()
            .filter(artifact -> !artifact.getGroupId().equals(project.getGroupId()))
            .map(artifact -> dependency(project, artifact, licenses, shipped))
            .toList();
    }

    /**
     * Whether the module's SBOM describes the archive it repackages its dependencies into, as the
     * {@code shipped-sbom} goal rewrites the SBOM of a module that repackages into a JAR.
     *
     * @param project the module
     * @return whether the module repackages into a JAR
     */
    public static boolean repackaged(MavenProject project) {
        return JarPackaging.produced(project.getPackaging()) && ThirdPartyNoticesMojo.repackages(project);
    }

    /**
     * The dependencies of the compile or runtime scope that the module's product ships: in a module that
     * {@linkplain #repackaged(MavenProject) repackages}, those its archive holds, as {@link ShippedSbom} reads them,
     * and in any other module all of them.
     *
     * @param project the module
     * @return the shipped dependencies, ordered by identity
     */
    public static List<Artifact> shipped(MavenProject project) {
        List<Artifact> runtime = ModuleArtifacts.resolved(project).stream()
            .filter(artifact -> RUNTIME.contains(artifact.getScope()))
            .sorted(Comparator.comparing(ModuleArtifacts::identity)).toList();
        return repackaged(project) ? ShadeArtifacts.shipped(project, runtime).toList() : runtime;
    }

    private static ReportPackage dependency(
        MavenProject project, Artifact artifact, Map<String, List<String>> licenses, Set<Artifact> shipped
    ) {
        String coordinate = gav(artifact);
        List<String> declarations = Optional.ofNullable(licenses.get(coordinate))
            .orElseThrow(() -> new IllegalStateException("License inventory omitted " + coordinate));
        Optional<LicenseMetadata> metadata = MavenLicenseMetadata.verified(artifact, declarations);
        String scope = scope(artifact, shipped);
        boolean direct = project.getDependencies().stream().anyMatch(
            dependency -> artifact.getGroupId().equals(dependency.getGroupId()) && artifact.getArtifactId().equals(
                dependency.getArtifactId()
            )
                && artifact.getVersion().equals(dependency.getVersion())
        );
        ReportUse use = new ReportUse(project.getId(), scope, direct ? "Direct" : "Transitive");
        Path file = Objects.requireNonNull(artifact.getFile(), "Unresolved dependency archive").toPath();
        Map<String, String> notices = use.production() ? ReportNotices.read(file) : Map.of();
        Map<String, String> complete = Stream.concat(
            notices.entrySet().stream(), metadata.stream().flatMap(entry -> entry.notices().entrySet().stream())
        ).collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue));
        String identity = ModuleArtifacts.identity(artifact);
        return new ReportPackage(
            identity, metadata.map(entry -> List.of(entry.license())).orElse(declarations), List.of(use), complete
        );
    }

    // A dependency the archive of a repackaging module leaves out is no production one, as its SBOM marks it.
    private static String scope(Artifact artifact, Set<Artifact> shipped) {
        String resolved = Optional.ofNullable(artifact.getScope()).orElseThrow();
        return RUNTIME.contains(resolved) && !shipped.contains(artifact) ? ReportUse.EXCLUDED : resolved;
    }

    static String gav(Artifact artifact) {
        return artifact.getGroupId() + ':' + artifact.getArtifactId() + ':' + artifact.getVersion();
    }
}
