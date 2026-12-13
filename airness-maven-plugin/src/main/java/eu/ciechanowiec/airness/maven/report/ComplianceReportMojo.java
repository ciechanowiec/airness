package eu.ciechanowiec.airness.maven.report;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.report.ComplianceReport;
import eu.ciechanowiec.airness.maven.AbstractGovernanceMojo;
import eu.ciechanowiec.airness.maven.RepositoryProjects;
import eu.ciechanowiec.airness.maven.image.ModuleImages;
import eu.ciechanowiec.airness.maven.report.evidence.ReportModule;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import javax.inject.Inject;
import org.apache.maven.plugins.annotations.Execute;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.plugins.annotations.ResolutionScope;
import org.apache.maven.project.MavenProject;
import org.apache.maven.project.ProjectBuilder;
import org.jspecify.annotations.Nullable;

/**
 * Regenerates dependency evidence, lists the images every module ships from its own base directory, and writes an
 * aggregate compliance report outside full verification.
 */
@Mojo(
    name = "compliance-report", aggregator = true, requiresDependencyResolution = ResolutionScope.TEST,
    threadSafe = true
)
@Execute(phase = LifecyclePhase.PACKAGE)
public final class ComplianceReportMojo extends AbstractGovernanceMojo {

    private final ProjectBuilder builder;

    @Parameter(property = "airness.compliance.output")
    private @Nullable String output;

    /**
     * Uses Maven's model builder, which reads the published POM of an archive a dependency nests.
     *
     * @param builder the Maven project builder
     */
    @Inject
    public ComplianceReportMojo(ProjectBuilder builder) {
        this.builder = builder;
    }

    @Override
    protected List<Findings> findings() {
        if (!ReportProjects.extended(this.project())) {
            throw new IllegalStateException("Compliance reporting needs Extended evidence; use -Pextended");
        }
        List<MavenProject> projects = ReportProjects.required(this.session().getProjects()).stream()
            .map(ReportProjects::executed).toList();
        Findings unlisted = ModuleImages.listEvery(projects);
        ReportInputs inputs = new ReportInputs(
            this.session().getRequest().getStartTime().toInstant(), this.builder,
            this.session().getProjectBuildingRequest()
        );
        DevContainerReport container = DevContainerReport.read(
            this.repositoryRoot(), RepositoryProjects.selfRepository(this.session().getTopLevelProject()),
            this.getLog()::info
        );
        List<ReportModule> modules = container.joined(projects.stream().map(inputs::read).toList());
        ComplianceReport report = ReportGeneration.from(this.session(), this.project(), this.enforced()).reportOnly()
            .write(
                modules, Optional.ofNullable(this.output)
            );
        this.getLog().info("Compliance report written: " + report.fileStem() + ".html and .pdf");
        return Stream.concat(
            Stream.of(
                unlisted, new Findings("Dependency compliance report", report.inventory().failures()),
                ImageReportInputs.repairs(modules)
            ), container.findings().stream()
        ).toList();
    }
}
