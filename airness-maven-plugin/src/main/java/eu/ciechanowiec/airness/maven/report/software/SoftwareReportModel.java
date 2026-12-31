package eu.ciechanowiec.airness.maven.report.software;

import com.fasterxml.jackson.databind.JsonNode;
import eu.ciechanowiec.airness.governance.report.ReportInventory;
import eu.ciechanowiec.airness.governance.report.ReportPackage;
import eu.ciechanowiec.airness.governance.report.ReportSource;
import eu.ciechanowiec.airness.governance.software.ComponentGroup;
import eu.ciechanowiec.airness.governance.software.LicenseFile;
import eu.ciechanowiec.airness.governance.software.SharedLicenses;
import eu.ciechanowiec.airness.governance.software.SoftwareComponent;
import eu.ciechanowiec.airness.governance.software.SoftwareEvidence;
import eu.ciechanowiec.airness.governance.software.SoftwareImage;
import eu.ciechanowiec.airness.governance.software.SoftwareProject;
import eu.ciechanowiec.airness.governance.software.SoftwareReport;
import eu.ciechanowiec.airness.maven.report.evidence.ReportJson;
import eu.ciechanowiec.airness.maven.report.evidence.ReportModule;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.apache.maven.project.MavenProject;

/**
 * Joins what the build collected into the model of the software report.
 *
 * @param root      the repository
 * @param project   the project the report describes
 * @param traits    the checks that ran for this project alone
 * @param generated what a generator writes, as paths and globs within the repository
 * @param own       the project itself, which is no third-party software
 */
public record SoftwareReportModel(
    Path root, SoftwareProject project, Set<SoftwareEvidence.Trait> traits, List<String> generated,
    OwnParts own
) {

    public SoftwareReportModel {
        traits = Set.copyOf(traits);
        generated = List.copyOf(generated);
    }

    /**
     * Prepares the model of a build.
     *
     * @param root      the repository
     * @param reactor   every module of the repository, the root project first
     * @param projects  the modules the report covers
     * @param generated what a generator writes, as paths and globs within the repository
     * @return the model, which the evidence of the modules completes
     */
    public static SoftwareReportModel of(
        Path root, List<MavenProject> reactor, Collection<MavenProject> projects, Collection<String> generated
    ) {
        return new SoftwareReportModel(
            root, ProjectIdentity.of(reactor.getFirst()), CheckedTraits.of(projects), List.copyOf(generated),
            OwnParts.of(root, reactor)
        );
    }

    /**
     * Builds the model.
     *
     * @param modules   the evidence of the modules
     * @param inventory the evaluated packages and advisories
     * @param source    the source identity and the reasons the report is a draft
     * @param sbom      the SBOM beside the report
     * @return everything the report states
     */
    public SoftwareReport of(
        Collection<ReportModule> modules, ReportInventory inventory, ReportSource source, Sbom sbom
    ) {
        JsonNode document = ReportJson.parse(sbom.text());
        List<SoftwareComponent> components = SoftwareComponents.of(inventory, this.own).read(document);
        Instant created = Instant.parse(source.generatedAt());
        boolean checked = source.draftReasons().stream().allMatch(ReportSource.DIRTY::equals);
        return new SoftwareReport(
            this.project, components,
            new SoftwareReport.Licenses(inventory.policy(), SharedLicenses.of(files(components, inventory))),
            modules.stream().flatMap(module -> module.shipped().stream()).distinct()
                .sorted(Comparator.comparing(SoftwareImage::path)).toList(),
            SoftwareFindings.of(components, LocalDate.ofInstant(created, ZoneOffset.UTC)).read(inventory.advisories()),
            SourceSurvey.of(this.root, this.generated).read(source.commit(), source.dirty()),
            new SoftwareEvidence(
                created, scanned(modules), sbom.file(), ReportJson.hash(sbom.text()),
                source.draftReasons(), checked, this.traits
            )
        );
    }

    private static List<LicenseFile> files(Collection<SoftwareComponent> components, ReportInventory inventory) {
        Map<String, SoftwareComponent> included = components.stream()
            .filter(component -> component.group() == ComponentGroup.INCLUDED)
            .collect(Collectors.toUnmodifiableMap(SoftwareComponent::reference, component -> component));
        Set<String> references = included.keySet();
        return inventory.packages().stream().filter(entry -> references.contains(entry.coordinate())).flatMap(
            entry -> entry.notices().entrySet().stream().sorted(Map.Entry.comparingByKey())
                .map(file -> file(entry, included, file.getValue()))
        ).filter(file -> !file.text().isBlank()).toList();
    }

    private static LicenseFile file(ReportPackage entry, Map<String, SoftwareComponent> included, String text) {
        String name = Optional.ofNullable(included.get(entry.coordinate())).map(SoftwareComponent::name).orElseThrow();
        return new LicenseFile(entry.coordinate(), name, text);
    }

    // The oldest state, because the report may claim no newer one than every module has.
    private static Instant scanned(Collection<ReportModule> modules) {
        return modules.stream().map(module -> Instant.parse(module.evidence().getOrDefault(ReportModule.NVD_STATE, "")))
            .min(Comparator.naturalOrder()).orElseThrow(() -> new IllegalStateException("The report covers no module"));
    }

    /**
     * The SBOM beside the report.
     *
     * @param file its name
     * @param text its content
     */
    public record Sbom(String file, String text) {
    }
}
