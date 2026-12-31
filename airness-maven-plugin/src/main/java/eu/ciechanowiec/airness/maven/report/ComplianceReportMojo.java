package eu.ciechanowiec.airness.maven.report;

import eu.ciechanowiec.airness.governance.Findings;
import java.util.List;
import javax.inject.Inject;
import org.apache.maven.plugin.BuildPluginManager;
import org.apache.maven.plugins.annotations.Execute;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.ResolutionScope;
import org.apache.maven.project.MavenProject;
import org.apache.maven.project.ProjectBuilder;

/**
 * Regenerates dependency evidence, lists the images every module ships from its own base directory, and writes an
 * software report outside full verification.
 */
@Mojo(
    name = "compliance-report", aggregator = true, requiresDependencyResolution = ResolutionScope.TEST,
    threadSafe = true
)
@Execute(phase = LifecyclePhase.PACKAGE)
public final class ComplianceReportMojo extends AbstractReportMojo {

    /**
     * Uses Maven's model builder, which reads the published POM of an archive a dependency nests.
     *
     * @param builder the Maven project builder
     * @param plugins Maven's plugin manager, which runs adocent
     */
    @Inject
    public ComplianceReportMojo(ProjectBuilder builder, BuildPluginManager plugins) {
        super(builder, plugins);
    }

    @Override
    protected List<Findings> findings() {
        if (!ReportProjects.extended(this.project())) {
            throw new IllegalStateException("Software reporting needs Extended evidence; use -Pextended");
        }
        List<MavenProject> projects = ReportProjects.required(this.session().getProjects()).stream()
            .map(ReportProjects::executed).toList();
        return this.written(projects, ReportGeneration::reportOnly);
    }
}
