package eu.ciechanowiec.airness.maven.lifecycle;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.asset.AssetSite;
import eu.ciechanowiec.airness.governance.java.JavaSuppressionCeilingCheck;
import eu.ciechanowiec.airness.governance.java.UnbuiltJavaCheck;
import eu.ciechanowiec.airness.governance.node.NodeSuppressionCeilingCheck;
import eu.ciechanowiec.airness.governance.report.ComplianceReport;
import eu.ciechanowiec.airness.maven.AbstractGovernanceMojo;
import eu.ciechanowiec.airness.maven.CommaList;
import eu.ciechanowiec.airness.maven.CompletionSession;
import eu.ciechanowiec.airness.maven.RepositoryProjects;
import eu.ciechanowiec.airness.maven.Scope;
import eu.ciechanowiec.airness.maven.TreeState;
import eu.ciechanowiec.airness.maven.asset.GeneratedDenialMojo;
import eu.ciechanowiec.airness.maven.asset.RepositorySites;
import eu.ciechanowiec.airness.maven.image.ModuleImages;
import eu.ciechanowiec.airness.maven.npm.NpmEvidence;
import eu.ciechanowiec.airness.maven.report.DevContainerReport;
import eu.ciechanowiec.airness.maven.report.ImageReportInputs;
import eu.ciechanowiec.airness.maven.report.ReportGeneration;
import eu.ciechanowiec.airness.maven.report.ReportInputs;
import eu.ciechanowiec.airness.maven.report.ReportProjects;
import eu.ciechanowiec.airness.maven.report.evidence.ReportModule;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import javax.inject.Inject;
import org.apache.maven.lifecycle.internal.LifecycleExecutionPlanCalculator;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.plugins.annotations.ResolutionScope;
import org.apache.maven.project.MavenProject;
import org.apache.maven.project.ProjectBuilder;
import org.eclipse.aether.SessionData;
import org.jspecify.annotations.Nullable;

/**
 * Records that this module has finished every harness execution, and closes the build once every module has.
 *
 * <p>This is the last execution an Airness parent binds in {@code verify}, and it first proves that from the
 * order Maven planned: nothing runs after it in {@code verify} and no goal named on the command line runs after
 * it, or it refuses the build before closing. It then records the module as complete. The module whose record
 * completes the set runs the closing step, once per invocation, sequentially or as the last of a parallel
 * build: the final tree comparison against the tree the first module saw, a refusal of every participating module
 * that holds code without inheriting an Airness parent, the suppression ceiling across the whole repository, and
 * under the extended profile the packages of every image a module's base directory builds, and one SBOM and one
 * compliance report for every module. A
 * module that fails never records itself, so a failed build never closes.
 */
@Mojo(
    name = "module-complete", defaultPhase = LifecyclePhase.VERIFY, requiresDependencyResolution = ResolutionScope.TEST,
    threadSafe = true
)
public final class ModuleCompleteMojo extends AbstractGovernanceMojo {

    @Parameter(property = "airness.compliance.output")
    private @Nullable String output;

    /**
     * Repository-relative paths of further files a generator owns, comma-separated, which the node suppression
     * ceiling leaves out beside the generated and pinned files the harness places.
     */
    @Parameter(property = "airness.generated.files")
    private @Nullable String generated;

    /**
     * Repository-relative paths this project has taken over from the harness, comma-separated.
     */
    @Parameter(property = "airness.assets.unmanaged")
    private @Nullable String unmanaged;

    private final LifecycleExecutionPlanCalculator plans;
    private final ProjectBuilder builder;

    /**
     * Uses Maven's own execution planner, and the builder that reads every module of the repository.
     *
     * @param plans   Maven's execution planner
     * @param builder the Maven project builder
     */
    @Inject
    public ModuleCompleteMojo(LifecycleExecutionPlanCalculator plans, ProjectBuilder builder) {
        this.plans = plans;
        this.builder = builder;
    }

    @Override
    protected List<String> refusals() {
        return CompletionOrderMojo.problems(this.plans, this.session(), this.project());
    }

    @Override
    protected List<Findings> findings() {
        List<MavenProject> required = ReportProjects.required(this.session().getProjects());
        Set<String> awaited = Closing.awaited(required);
        SessionData data = this.session().getRepositorySession().getData();
        if (!CompletionSession.complete(data, this.project().getId(), awaited)) {
            this.getLog().info("Module complete; closing waits for the other modules of this build");
            return List.of();
        }
        // Airness's own libraries inherit its aggregator, and its reactor builds them ahead of the parents. A build of
        // selected modules has one of them, rather than the aggregator, as its top-level project.
        boolean self = RepositoryProjects.selfTree(this.project(), this.repositoryRoot());
        List<MavenProject> covered = self ? required
            : Closing.covered(
                required, project -> this.session().getProjectDependencyGraph().getUpstreamProjects(project, true)
            );
        List<String> uncovered = Closing.uncovered(required, covered);
        uncovered.forEach(line -> this.getLog().warn(line));
        this.getLog().info("Every module of this build is complete; closing runs here");
        // This repository's own modules are held to both rules by its self tests, which also know the sources it keeps
        // as fixtures and starters, and the modules its Extended verification alone builds.
        Stream<Findings> ungoverned = self ? Stream.empty()
            : Stream.of(
                Closing.ungoverned(required),
                new UnbuiltJavaCheck(this.repositoryRoot(), Closing.claimed(this.session().getAllProjects())).findings()
            );
        return Stream.of(
            Stream.of(this.tree()), ungoverned, this.suppressions().stream(), this.report(covered, uncovered).stream()
        ).flatMap(stream -> stream).toList();
    }

    private Findings tree() {
        // The profile as the invocation selected it: a project declaring a profile of the same id, active by default,
        // cannot switch the comparison off for the whole repository.
        if (ReportProjects.formatting(this.session().getRequest())) {
            this.getLog().info("The format profile intentionally edits sources; the closing tree comparison is off");
            return Closing.tree(true);
        }
        return Closing.tree(
            TreeState.unchangedSinceStart(this.session().getRepositorySession().getData(), this.repositoryRoot())
        );
    }

    private List<Findings> suppressions() {
        List<Path> javaRoots = this.reactorSourceRoots();
        List<Path> nodeDirectories = this.session().getAllProjects().stream()
            .flatMap(project -> NpmEvidence.directories(project).stream()).toList();
        Stream<Findings> java = javaRoots.isEmpty() ? Stream.empty() : this.javaSuppressions(javaRoots).stream();
        Stream<Findings> node = nodeDirectories.isEmpty() ? Stream.empty()
            : this.nodeSuppressions(nodeDirectories).stream();
        return Stream.concat(java, node).toList();
    }

    private List<Findings> javaSuppressions(List<Path> javaRoots) {
        JavaSuppressionCeilingCheck check = new JavaSuppressionCeilingCheck(
            this.repositoryRoot(), javaRoots,
            DeclaredExclusions.java(this.repositoryRoot(), this.session().getAllProjects())
        );
        this.getLog().info("Suppressions in force: " + check.count() + " of " + check.ceiling() + " allowed");
        Scope.requireJavaSources(check.scanned(), javaRoots);
        return check.findings();
    }

    // The node ceiling reads only code the project wrote: the files the harness pins and the files a layer or the
    // project declares generated are left out. The files a manifest takes out of the coverage floor count.
    private List<Findings> nodeSuppressions(List<Path> directories) {
        Path root = this.repositoryRoot();
        List<AssetSite> sites = RepositorySites.read(this.builder, this.session().getProjectBuildingRequest(), root);
        List<String> excluded = GeneratedDenialMojo.denied(
            root, sites, CommaList.entries(this.generated), CommaList.entries(this.unmanaged)
        );
        NodeSuppressionCeilingCheck check = new NodeSuppressionCeilingCheck(
            root, Closing.nodeSources(root, directories, excluded), DeclaredExclusions.node(root, directories)
        );
        this.getLog().info("Node suppressions in force: " + check.count() + " of " + check.ceiling() + " allowed");
        return check.findings();
    }

    private List<Findings> report(Collection<MavenProject> covered, List<String> uncovered) {
        if (!ReportProjects.extended(this.project())) {
            return List.of();
        }
        // Every module is packaged by now, so a Dockerfile that copies the archive of another builds too.
        Findings unlisted = ModuleImages.listEvery(covered);
        ReportInputs inputs = new ReportInputs(
            this.session().getRequest().getStartTime().toInstant(), this.builder,
            this.session().getProjectBuildingRequest()
        );
        DevContainerReport container = DevContainerReport.read(
            this.repositoryRoot(), RepositoryProjects.selfRepository(this.session().getTopLevelProject()),
            this.getLog()::info
        );
        List<ReportModule> modules = container.joined(covered.stream().map(inputs::read).toList());
        ComplianceReport report = ReportGeneration.from(this.session(), this.project(), this.enforced()).qualified(
            uncovered
        ).write(
            modules, Optional.ofNullable(this.output)
        );
        this.getLog().info("Compliance report and SBOM written: " + report.fileStem() + ".html and .pdf");
        return Stream.concat(
            Stream.of(
                unlisted, new Findings("Dependency compliance report", report.inventory().failures()),
                ImageReportInputs.repairs(modules)
            ), container.findings().stream()
        ).toList();
    }
}
