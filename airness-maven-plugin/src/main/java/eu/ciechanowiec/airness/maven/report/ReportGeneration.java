package eu.ciechanowiec.airness.maven.report;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.report.ReportAdvisory;
import eu.ciechanowiec.airness.governance.report.ReportInventory;
import eu.ciechanowiec.airness.governance.report.ReportPackage;
import eu.ciechanowiec.airness.governance.report.ReportSource;
import eu.ciechanowiec.airness.governance.report.TreeFingerprint;
import eu.ciechanowiec.airness.maven.npm.NpmReportInputs;
import eu.ciechanowiec.airness.maven.report.evidence.ReportModule;
import eu.ciechanowiec.airness.maven.report.software.SoftwareReportModel;
import eu.ciechanowiec.airness.maven.report.software.WritingProject;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.project.MavenProject;

/**
 * Assembles, writes and publishes a report only while its source fingerprint still agrees.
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
     * The generation of a build's software report, qualified by the build's selection, enforcement and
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
                    UnlistedImages.reasons(session.getProjects()).stream()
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
                    "The report was created on its own, without the checks of a complete build."
                )
            ).toList()
        );
    }

    /**
     * Writes the software report and its SBOM, checking that the tree did not change while they were written.
     *
     * @param modules     the evidence of the modules
     * @param model       joins the evidence into what the report states
     * @param writing     checks and converts the report
     * @param destination the directory to publish to, relative to the root, or the build's compliance directory
     *                    when empty
     * @return what was written
     */
    public Written write(
        List<ReportModule> modules, SoftwareReportModel model, WritingProject writing, Optional<String> destination
    ) {
        Path root = this.project.root();
        ReportSource source = this.source();
        unchanged(root, source);
        List<ReportPackage> packages = ReportAggregation.packages(modules);
        ReportInventory inventory = this.inventory(modules, packages);
        String sbom = DescribedSbom.of(
            ReportSbom.assemble(packages.stream().map(this::named).toList(), modules), model.project(),
            source.generatedAt()
        );
        ReportNames names = new ReportNames(this.project.name(), source.commit());
        WritingProject.Printed printed = writing.printed(
            model.of(modules, inventory, source, new SoftwareReportModel.Sbom(names.sbom(), sbom))
        );
        unchanged(root, source);
        Path directory = destination.map(root::resolve).orElseGet(() -> this.project.build().resolve("compliance"));
        new ReportPublication(root, directory, names).publish(sbom, printed.pdf());
        unchanged(root, source);
        return new Written(directory.resolve(names.report()), inventory.failures(), printed.findings());
    }

    // Each license as the policy names it, which is the SPDX identifier wherever there is one.
    private ReportPackage named(ReportPackage entry) {
        return new ReportPackage(
            entry.coordinate(), entry.licenses().stream().map(this.project.policy()::display).toList(), entry.uses(),
            entry.notices()
        );
    }

    ReportInventory inventory(List<ReportModule> modules, List<ReportPackage> packages) {
        return new ReportInventory(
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
    }

    private ReportSource source() {
        List<String> reasons = Stream.concat(this.initial.draftReasons().stream(), this.qualifications.stream())
            .toList();
        return new ReportSource(this.initial.commit(), this.initial.fingerprint(), Instant.now().toString(), reasons);
    }

    private static void unchanged(Path root, ReportSource source) {
        if (!source.fingerprint().equals(TreeFingerprint.from(root))) {
            throw new IllegalStateException("Report evidence does not describe the current tree; regenerate it");
        }
    }

    /**
     * What a generation wrote.
     *
     * @param report   the report
     * @param failures what keeps the project from meeting its dependency policy
     * @param text     what adocent found in the text of the report
     */
    public record Written(Path report, List<String> failures, Findings text) {

        public Written {
            failures = List.copyOf(failures);
        }
    }
}
