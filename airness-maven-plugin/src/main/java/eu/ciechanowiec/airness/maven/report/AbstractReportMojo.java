package eu.ciechanowiec.airness.maven.report;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.maven.AbstractGovernanceMojo;
import eu.ciechanowiec.airness.maven.RepositoryProjects;
import eu.ciechanowiec.airness.maven.asset.RepositorySettings;
import eu.ciechanowiec.airness.maven.image.ModuleImages;
import eu.ciechanowiec.airness.maven.report.evidence.ReportModule;
import eu.ciechanowiec.airness.maven.report.software.SoftwareReportModel;
import eu.ciechanowiec.airness.maven.report.software.WritingProject;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import org.apache.maven.plugin.BuildPluginManager;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.project.MavenProject;
import org.apache.maven.project.ProjectBuilder;
import org.eclipse.aether.SessionData;
import org.jspecify.annotations.Nullable;

/**
 * A goal that writes the software report of a build whose every module is packaged: the closing step of Extended
 * verification, or the goal that writes the report on its own.
 */
public abstract class AbstractReportMojo extends AbstractGovernanceMojo {

    private final ProjectBuilder builder;
    private final BuildPluginManager plugins;

    @Parameter(property = "airness.compliance.output")
    private @Nullable String output;

    /**
     * Repository-relative paths of further files a generator owns, comma-separated.
     */
    @Parameter(property = RepositorySettings.GENERATED)
    private @Nullable String generated;

    /**
     * Uses Maven's model builder, which reads the published POM of an archive a dependency nests, and its plugin
     * manager, which runs adocent.
     *
     * @param builder the Maven project builder
     * @param plugins the plugin manager
     */
    protected AbstractReportMojo(ProjectBuilder builder, BuildPluginManager plugins) {
        this.builder = builder;
        this.plugins = plugins;
    }

    /**
     * The settings that govern the repository, whichever module this goal runs in.
     *
     * @return the settings
     */
    protected final RepositorySettings settings() {
        return RepositorySettings.of(
            this.builder, this.session().getProjectBuildingRequest(), this.project(), this.repositoryRoot()
        );
    }

    /**
     * The files the repository declares generated.
     *
     * @param settings the settings that govern the repository
     * @return their repository-relative paths
     */
    protected final List<String> generated(RepositorySettings settings) {
        return settings.entries(RepositorySettings.GENERATED, this.generated);
    }

    /**
     * Maven's model builder.
     *
     * @return the Maven project builder
     */
    protected final ProjectBuilder builder() {
        return this.builder;
    }

    /**
     * Lists the images the modules ship from their own base directories, reads every module's evidence, and writes the
     * report.
     *
     * @param projects  the modules the report covers, in the order Maven builds them
     * @param qualified adds the reasons this goal has to call the report a draft
     * @return the verdicts of the report
     */
    protected final List<Findings> written(List<MavenProject> projects, UnaryOperator<ReportGeneration> qualified) {
        SessionData data = this.session().getRepositorySession().getData();
        // Every module is packaged by now, so a Dockerfile that copies the archive of another builds too.
        Findings unlisted = ModuleImages.listEvery(projects, data);
        ReportInputs inputs = new ReportInputs(
            this.session().getRequest().getStartTime().toInstant(), this.builder,
            this.session().getProjectBuildingRequest(), this.getLog()::warn
        );
        DevContainerReport container = DevContainerReport.read(
            this.repositoryRoot(), RepositoryProjects.selfRepository(this.session().getTopLevelProject()),
            this.getLog()::info
        );
        List<ReportModule> modules = container.joined(
            inputs.readAll(
                projects, BuildTools.of(data, ReportProjects.required(this.session().getAllProjects()))
            )
        );
        Path root = this.repositoryRoot();
        SoftwareReportModel model = SoftwareReportModel.of(
            root, this.reactor(), projects, this.settings().generatedFiles(this.generated)
        );
        ReportGeneration.Written report = qualified.apply(
            ReportGeneration.from(this.session(), this.project(), this.enforced())
        ).write(
            modules, model, WritingProject.of(this.plugins, this.session()), Optional.ofNullable(this.output)
        );
        this.getLog().info("Software report and SBOM written: " + report.report());
        return Stream.concat(
            Stream.of(
                unlisted, new Findings("Licenses and vulnerabilities in the software report", report.failures()),
                report.text(), ImageReportInputs.repairs(modules)
            ), container.findings().stream()
        ).toList();
    }

    private List<MavenProject> reactor() {
        List<MavenProject> all = this.session().getAllProjects();
        MavenProject root = ReportProjects.root(all);
        return Stream.concat(Stream.of(root), all.stream().filter(project -> !project.equals(root))).toList();
    }
}
