package eu.ciechanowiec.airness.maven.report;

import eu.ciechanowiec.airness.governance.report.LicenseExpression;
import eu.ciechanowiec.airness.governance.report.ReportPackage;
import eu.ciechanowiec.airness.governance.report.ReportUse;
import eu.ciechanowiec.airness.maven.shipped.EmbeddedComponents;
import eu.ciechanowiec.airness.maven.shipped.MavenLicenseMetadata;
import eu.ciechanowiec.airness.maven.shipped.MavenReportArtifacts;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.apache.maven.artifact.Artifact;
import org.apache.maven.project.MavenProject;

/**
 * The components the dependencies of a repackaging module carry inside its finished archive.
 *
 * <p>Each one, a Ruby gem or an archive nested in a Maven repository's layout, is a production package of its own,
 * which
 * the dependency that carries it depends on, with the legal files it carries and, for a nested archive, the licenses
 * its
 * published POM declares. A carried archive that is a dependency the module resolved is that dependency, so it is not
 * listed twice.
 *
 * @param module     the module's id
 * @param carried    what each shipped dependency carries, by the dependency's identity, as the shipped SBOM lists it
 * @param references each carried component by its reference, or by the coordinate of the dependency it is
 */
record CarriedReportInputs(
    String module, Map<String, List<EmbeddedComponents.Embedded>> carried, Map<String, String> references
) {

    CarriedReportInputs {
        carried = Map.copyOf(carried);
        references = Map.copyOf(references);
    }

    /**
     * Reads what the finished archive of a module carries.
     *
     * @param project      the module
     * @param metadata     reads the published POM of an archive nested in a dependency
     * @param dependencies the module's resolved dependencies
     * @return the components, none for a module that repackages nothing
     * @throws IllegalStateException when a repackaging module has no finished archive
     */
    static CarriedReportInputs read(
        MavenProject project, MavenLicenseMetadata metadata, List<ReportPackage> dependencies
    ) {
        Map<String, List<EmbeddedComponents.Embedded>> carried = carried(project, metadata);
        return new CarriedReportInputs(
            project.getId(), carried, carried.values().stream().flatMap(List::stream).collect(
                Collectors.toUnmodifiableMap(
                    EmbeddedComponents.Embedded::reference, component -> identity(component, dependencies),
                    (first, _) -> first
                )
            )
        );
    }

    /**
     * The carried components that are no dependency of the module, each once, in the order of their references.
     *
     * @return the components, as packages the product ships
     */
    List<ReportPackage> packages() {
        return this.carried.values().stream().flatMap(List::stream)
            .filter(component -> component.reference().equals(this.reference(component)))
            .collect(
                Collectors.toMap(
                    EmbeddedComponents.Embedded::reference, this::embedded, (first, _) -> first, TreeMap::new
                )
            ).values().stream().toList();
    }

    /**
     * The edges from each shipped dependency to what it carries.
     *
     * @return the edges
     */
    Map<String, List<String>> graph() {
        return this.carried.entrySet().stream().filter(entry -> !entry.getValue().isEmpty()).collect(
            Collectors.toUnmodifiableMap(
                Map.Entry::getKey,
                entry -> entry.getValue().stream().map(this::reference).distinct().sorted().toList()
            )
        );
    }

    private static Map<String, List<EmbeddedComponents.Embedded>> carried(
        MavenProject project, MavenLicenseMetadata metadata
    ) {
        if (!MavenReportArtifacts.repackaged(project)) {
            return Map.of();
        }
        // The archive Maven holds against the project artifact is the finished one, whichever plugin repackaged it.
        Path finished = Optional.ofNullable(project.getArtifact()).map(Artifact::getFile).map(File::toPath)
            .orElseGet(() -> Path.of(project.getBuild().getDirectory(), project.getBuild().getFinalName() + ".jar"));
        if (!Files.isRegularFile(finished, LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalStateException("Missing finished archive " + finished + " of " + project.getId());
        }
        return metadata.licensed(
            EmbeddedComponents.carried(project, MavenReportArtifacts.shipped(project), finished)
        );
    }

    // The coordinate of the dependency a carried component is, or the component's own reference when it is none.
    private static String identity(EmbeddedComponents.Embedded component, List<ReportPackage> dependencies) {
        return dependencies.stream().map(ReportPackage::coordinate).filter(coordinate -> same(coordinate, component))
            .findFirst().orElse(component.reference());
    }

    private String reference(EmbeddedComponents.Embedded component) {
        return this.references.getOrDefault(component.reference(), component.reference());
    }

    // A carried component ships with the product, under each alternative its licenses declare, with the legal files
    // it carries.
    private ReportPackage embedded(EmbeddedComponents.Embedded component) {
        return new ReportPackage(
            component.reference(), component.licenses().stream().map(LicenseExpression::alternatives)
                .flatMap(List::stream).distinct().toList(),
            List.of(new ReportUse(this.module, ReportUse.PRODUCTION, ReportUse.BUNDLED)), component.notices()
        );
    }

    // Whether a dependency's coordinate names the Maven group, artifact and version of a carried component.
    private static boolean same(String coordinate, EmbeddedComponents.Embedded component) {
        String[] parts = coordinate.split(":", -1);
        return parts[0].equals(component.group()) && parts[1].equals(component.name())
            && parts[parts.length - 1].equals(component.version());
    }
}
