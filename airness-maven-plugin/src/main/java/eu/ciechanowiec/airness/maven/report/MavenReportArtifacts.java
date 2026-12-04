package eu.ciechanowiec.airness.maven.report;

import eu.ciechanowiec.airness.Justification;
import eu.ciechanowiec.airness.governance.report.ReportPackage;
import eu.ciechanowiec.airness.governance.report.ReportUse;
import eu.ciechanowiec.airness.maven.report.evidence.ModuleArtifacts;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.maven.artifact.Artifact;
import org.apache.maven.project.MavenProject;
import org.apache.maven.project.ProjectBuilder;
import org.apache.maven.project.ProjectBuildingRequest;

/**
 * Resolves published POM license declarations through Maven's own effective model builder.
 *
 * @param builder Maven model builder
 * @param request active Maven model-building settings
 */
record MavenReportArtifacts(ProjectBuilder builder, ProjectBuildingRequest request) {

    ReportPackage tool(Artifact artifact, String module) {
        List<String> licenses = new MavenLicenseMetadata(this.builder, this.request).declarations(artifact);
        Optional<LicenseMetadata> metadata = MavenLicenseMetadata.verified(artifact, licenses);
        return new ReportPackage(
            ModuleArtifacts.identity(artifact), metadata.map(entry -> List.of(entry.license())).orElse(licenses),
            List.of(new ReportUse(module, ReportUse.BUILD, "Transitive")),
            metadata.map(LicenseMetadata::notices).orElse(Map.of())
        );
    }

    static List<ReportPackage> dependencies(MavenProject project, Map<String, List<String>> licenses) {
        Set<Artifact> artifacts = ModuleArtifacts.resolved(project);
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
            .map(artifact -> dependency(project, artifact, licenses))
            .toList();
    }

    @Justification(
        "Maven's copy constructor omits retained resolved artifacts. Its clone preserves the checked graph"
            + " so the report can restore a private filter without mutating reactor projects or resolving again."
    )
    @SuppressWarnings("UseOfClone")
    private static ReportPackage dependency(
        MavenProject project, Artifact artifact, Map<String, List<String>> licenses
    ) {
        String coordinate = gav(artifact);
        List<String> declarations = Optional.ofNullable(licenses.get(coordinate))
            .orElseThrow(() -> new IllegalStateException("License inventory omitted " + coordinate));
        Optional<LicenseMetadata> metadata = MavenLicenseMetadata.verified(artifact, declarations);
        String scope = Optional.ofNullable(artifact.getScope()).orElseThrow();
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

    static String gav(Artifact artifact) {
        return artifact.getGroupId() + ':' + artifact.getArtifactId() + ':' + artifact.getVersion();
    }
}
