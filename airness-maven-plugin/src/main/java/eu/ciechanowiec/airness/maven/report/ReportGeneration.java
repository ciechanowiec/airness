package eu.ciechanowiec.airness.maven.report;

import eu.ciechanowiec.airness.governance.report.ComplianceReport;
import eu.ciechanowiec.airness.governance.report.ComplianceReportHtml;
import eu.ciechanowiec.airness.governance.report.ReportAdvisory;
import eu.ciechanowiec.airness.governance.report.ReportEvidence;
import eu.ciechanowiec.airness.governance.report.ReportInventory;
import eu.ciechanowiec.airness.governance.report.ReportPackage;
import eu.ciechanowiec.airness.governance.report.ReportSource;
import eu.ciechanowiec.airness.governance.report.TreeFingerprint;
import eu.ciechanowiec.airness.maven.npm.NpmReportInputs;
import eu.ciechanowiec.airness.maven.report.evidence.ReportJson;
import eu.ciechanowiec.airness.maven.report.evidence.ReportModule;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.project.MavenProject;

/**
 * Assembles, prints, and publishes a report only while its source fingerprint still agrees.
 *
 * @param initial        source fingerprint captured before verification
 * @param project        destination and inherited policy
 * @param qualifications additional draft reasons
 */
public record ReportGeneration(ReportSource initial, ReportProject project, List<String> qualifications) {

    public ReportGeneration {
        qualifications = List.copyOf(qualifications);
    }

    /**
     * The generation of a build's compliance report, qualified by the build's selection, enforcement and
     * evidence.
     *
     * @param session  the Maven session
     * @param owner    the module that writes the report
     * @param enforced whether the checks failed the build on what they found
     * @return the generation
     */
    public static ReportGeneration from(MavenSession session, MavenProject owner, boolean enforced) {
        return new ReportGeneration(
            ReportSession.source(session.getRepositorySession().getData()),
            ReportProject.from(ReportProjects.root(session.getAllProjects()), owner),
            Stream.concat(
                ReportProjects.qualifications(
                    session.getProjects(),
                    ReportProjects.partial(session.getProjects(), session.getAllProjects()),
                    enforced
                ).stream(),
                Stream.concat(
                    NpmReportInputs.qualifications(session.getProjects()).stream(),
                    ImageReportInputs.qualifications(session.getProjects()).stream()
                )
            ).toList()
        );
    }

    /**
     * This generation with further qualifications.
     *
     * @param reasons the qualifications to add
     * @return the qualified generation
     */
    public ReportGeneration qualified(List<String> reasons) {
        return new ReportGeneration(
            this.initial, this.project, Stream.concat(this.qualifications.stream(), reasons.stream()).toList()
        );
    }

    ReportGeneration reportOnly() {
        return new ReportGeneration(
            this.initial, this.project,
            Stream.concat(
                this.qualifications.stream(),
                Stream.of(
                    "Checks not run: the report was generated on its own, so it doesn't show that the checks passed."
                )
            ).toList()
        );
    }

    /**
     * Renders the report of the modules to HTML and PDF and publishes both, checking that the tree did not
     * change while it was written.
     *
     * @param modules     the report inputs of the modules
     * @param destination the directory to publish to, relative to the root, or the build's compliance directory
     *                    when empty
     * @return the report
     */
    public ComplianceReport write(List<ReportModule> modules, Optional<String> destination) {
        Path root = this.project.root();
        ComplianceReport report = this.assemble(modules);
        unchanged(root, report.source());
        String html = ComplianceReportHtml.render(report);
        byte[] pdf = ReportPdf.print(html);
        unchanged(root, report.source());
        Path directory = destination.map(root::resolve)
            .orElseGet(
                () -> this.project.build().resolve("compliance")
            );
        new ReportPublication(root, directory, report.fileStem()).publish(html, pdf);
        unchanged(root, report.source());
        return report;
    }

    ComplianceReport assemble(List<ReportModule> modules) {
        List<ReportPackage> packages = ReportAggregation.packages(modules);
        ReportInventory inventory = new ReportInventory(
            packages,
            List.copyOf(
                modules.stream().flatMap(module -> module.advisories().stream()).collect(
                    Collectors.toMap(
                        advisory -> Map.entry(advisory.key(), advisory.mitigation()), advisory -> advisory,
                        ReportAdvisory::merge
                    )
                ).values()
            ),
            this.project.policy(),
            modules.stream().flatMap(module -> module.images().stream()).distinct().toList()
        );
        String sbom = ReportSbom.assemble(packages, modules);
        Map<String, String> provenance = Stream.concat(
            facts(modules, sbom).entrySet().stream(),
            this.project.identity().tools().entrySet().stream()
        ).collect(
            Collectors.toUnmodifiableMap(
                Map.Entry::getKey,
                Map.Entry::getValue
            )
        );
        ReportEvidence evidence = new ReportEvidence(sbom, "{}", provenance);
        String name = this.project.identity().name();
        ReportSource source = this.source();
        ComplianceReport assembled = new ComplianceReport(name, source, inventory, evidence);
        String downloads = ReportJson.encode(Map.of("sbom", sbom, "csv", assembled.csv()));
        return new ComplianceReport(name, source, inventory, new ReportEvidence(sbom, downloads, evidence.facts()));
    }

    private ReportSource source() {
        List<String> reasons = Stream.concat(this.initial.draftReasons().stream(), this.qualifications.stream())
            .toList();
        return new ReportSource(this.initial.commit(), this.initial.fingerprint(), Instant.now().toString(), reasons);
    }

    private static Map<String, String> facts(List<ReportModule> modules, String sbom) {
        Map<String, String> hashes = modules.stream().flatMap(
            module -> Stream.of(
                Map.entry(module.coordinate() + " SBOM SHA-256", module.evidence().get("SBOM SHA-256")),
                Map.entry(module.coordinate() + " scanner SHA-256", module.evidence().get("Scanner SHA-256")),
                Map.entry(module.coordinate() + " scan date", module.evidence().get("Scan date"))
            )
        ).collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue));
        Map<String, String> facts = Stream.concat(
            hashes.entrySet().stream(), Stream.of(
                Map.entry("Aggregate SBOM SHA-256", ReportJson.hash(sbom)),
                Map.entry("Modules", modules.stream().map(ReportModule::coordinate).collect(Collectors.joining(", ")))
            )
        ).collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
        String listers = modules.stream().map(module -> module.evidence().get(ReportInputs.IMAGE_LISTER))
            .filter(Objects::nonNull).flatMap(names -> Stream.of(names.split(", ", -1)))
            .filter(name -> !name.isEmpty()).distinct().sorted()
            .collect(Collectors.joining(", "));
        if (!listers.isEmpty()) {
            facts.put(ReportInputs.IMAGE_LISTER, listers);
        }
        return Map.copyOf(facts);
    }

    private static void unchanged(Path root, ReportSource source) {
        if (!source.fingerprint().equals(TreeFingerprint.from(root))) {
            throw new IllegalStateException("Compliance evidence does not describe the current tree; regenerate it");
        }
    }
}
