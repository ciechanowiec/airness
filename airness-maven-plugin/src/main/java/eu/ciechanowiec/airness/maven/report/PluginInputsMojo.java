package eu.ciechanowiec.airness.maven.report;

import eu.ciechanowiec.airness.maven.AbstractPreflightMojo;
import eu.ciechanowiec.airness.maven.RepositoryProjects;
import eu.ciechanowiec.airness.maven.report.evidence.ReportGraph;
import eu.ciechanowiec.airness.maven.report.software.WritingProject;
import eu.ciechanowiec.airness.maven.scanner.ScannerResources;
import eu.ciechanowiec.airness.maven.shipped.MavenReportArtifacts;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.inject.Inject;
import lombok.SneakyThrows;
import org.apache.maven.lifecycle.internal.GoalTask;
import org.apache.maven.lifecycle.internal.LifecycleExecutionPlanCalculator;
import org.apache.maven.lifecycle.internal.LifecycleTask;
import org.apache.maven.model.Extension;
import org.apache.maven.model.Plugin;
import org.apache.maven.plugin.MojoExecution;
import org.apache.maven.plugin.internal.PluginDependenciesResolver;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.project.MavenProject;
import org.apache.maven.project.ProjectBuilder;
import org.eclipse.aether.artifact.Artifact;
import org.eclipse.aether.resolution.ArtifactResult;
import org.eclipse.aether.resolution.DependencyResult;
import org.eclipse.aether.util.filter.ScopeDependencyFilter;
import org.jspecify.annotations.Nullable;

/**
 * Supplies the vulnerability scanner with the plugin dependencies Maven actually resolves.
 *
 * <p>Dependency-Check's native plugin scan resolves published POMs without plugin dependency overrides.
 * That reports replaced versions and misses their replacements. Maven's own resolver applies those
 * overrides. The execution plan also distinguishes active tools from unused lifecycle defaults.
 *
 * <p>It also names the project's suppression documents for the scan, without the entries that excuse a runtime or
 * a system package of an image, which the scan never reads and the software report applies.
 */
@Mojo(name = "plugin-inputs", defaultPhase = LifecyclePhase.PREPARE_PACKAGE, threadSafe = true)
public final class PluginInputsMojo extends AbstractPreflightMojo {

    private static final String NO_EXCEPTIONS = "<suppressions xmlns=\""
        + "https://jeremylong.github.io/DependencyCheck/dependency-suppression.1.3.xsd\"/>\n";

    // The property the parent hands Dependency-Check, which this sets for the module before the scan.
    private static final String SUPPRESSIONS = "airness.dependency-check.suppressions";

    /**
     * The Dependency-Check suppression documents this project declared, if it declared any.
     */
    @Parameter(property = "airness.dependency-check.suppression.file")
    private @Nullable String suppressionFile;

    private final LifecycleExecutionPlanCalculator plans;
    private final PluginDependenciesResolver resolver;
    private final ProjectBuilder builder;

    /**
     * Uses the same planning and resolution components as Maven's plugin loader.
     *
     * @param plans    Maven's execution planner
     * @param resolver Maven's plugin dependency resolver
     * @param builder  Maven's effective model builder
     */
    @Inject
    public PluginInputsMojo(
        LifecycleExecutionPlanCalculator plans, PluginDependenciesResolver resolver,
        ProjectBuilder builder
    ) {
        this.plans = plans;
        this.resolver = resolver;
        this.builder = builder;
    }

    @Override
    protected boolean applies() {
        return true;
    }

    @Override
    @SneakyThrows
    protected List<String> problems() {
        boolean self = RepositoryProjects.selfBuild(this.session().getTopLevelProject(), this.project());
        List<MavenProject> projects = self ? this.session().getProjects() : List.of(this.project());
        List<PluginResolution> resolutions = projects.stream().flatMap(this::artifacts).toList();
        List<Artifact> resolved = resolutions.stream().flatMap(resolution -> resolution.artifacts().stream())
            .distinct().toList();
        Map<String, Path> artifacts = resolved.stream()
            .collect(
                Collectors.toUnmodifiableMap(
                    Artifact::toString, artifact -> Objects.requireNonNull(artifact.getPath()),
                    (first, _) -> first
                )
            );
        Path directory = this.project().getBasedir().toPath().resolve(this.project().getBuild().getDirectory())
            .resolve("airness/plugin-inputs");
        new PluginScanFiles(directory).write(artifacts);
        PluginReportInputs.write(
            directory, resolutions,
            new MavenReportArtifacts(this.builder, this.session().getProjectBuildingRequest())
        );
        ScannerResources.copy("eclipse-suppressions.xml", directory);
        ScannerResources.copy("testcontainers-suppressions.xml", directory);
        ScannerResources.copyApplicable(
            directory,
            resolved.stream().map(
                artifact -> "pkg:maven/" + artifact.getGroupId() + '/' + artifact.getArtifactId() + '@'
                    + artifact.getVersion() + "?type=" + artifact.getExtension()
            ).toList()
        );
        policy(self, "self-tool-suppressions.xml", directory);
        boolean spring = artifacts.keySet().stream()
            .anyMatch(coordinate -> coordinate.startsWith("org.springframework.boot:spring-boot-loader-tools:"));
        policy(spring, "spring-tool-suppressions.xml", directory);
        this.project().getProperties().setProperty(
            SUPPRESSIONS,
            PackageExceptions.scanned(this.suppressionFile, this.project().getBasedir().toPath(), directory)
        );
        this.getLog().info("Plugin vulnerability inputs: " + artifacts.size() + " resolved artifact(s)");
        return List.of();
    }

    @SneakyThrows
    private static void policy(boolean applies, String resource, Path directory) {
        if (applies) {
            ScannerResources.copy(resource, directory);
        } else {
            Files.writeString(directory.resolve(resource), NO_EXCEPTIONS);
        }
    }

    @SneakyThrows
    private Stream<PluginResolution> artifacts(MavenProject project) {
        List<Object> tasks = Stream.concat(Stream.of("clean", "deploy"), this.session().getGoals().stream())
            .distinct().map(PluginInputsMojo::task).toList();
        List<MojoExecution> executions = this.plans.calculateExecutionPlan(this.session(), project, tasks, false)
            .getMojoExecutions();
        Stream<Plugin> active = Stream.concat(
            executions.stream().map(execution -> effective(project, execution)),
            project.getBuildPlugins().stream().filter(Plugin::isExtensions)
        );
        return scanned(Stream.concat(active, project.getBuildExtensions().stream().map(PluginInputsMojo::extension)))
            .map(plugin -> this.artifacts(project, plugin));
    }

    @SneakyThrows
    private PluginResolution artifacts(MavenProject project, Plugin plugin) {
        Artifact root = this.resolver.resolve(
            plugin, project.getRemotePluginRepositories(), this.session().getRepositorySession()
        );
        DependencyResult resolved = this.resolver.resolvePluginAndFlatten(
            plugin, root, new ScopeDependencyFilter("provided", "test"), project.getRemotePluginRepositories(),
            this.session().getRepositorySession()
        );
        List<Artifact> artifacts = resolved.getArtifactResults().stream().map(ArtifactResult::getArtifact).toList();
        this.getLog().debug("Resolved " + plugin.getId() + ": " + artifacts);
        return new PluginResolution(
            project.getId(), root, artifacts,
            ReportGraph.resolved(resolved.getRoot(), artifacts)
        );
    }

    /**
     * The plugins to scan. The closing step runs its own release of adocent, which no execution plan names. It joins
     * the others only after the repeated ones left, because two releases of a plugin are equal to Maven.
     *
     * @param planned the plugins the build names
     * @return each of them once, and the one the closing step runs
     */
    static Stream<Plugin> scanned(Stream<Plugin> planned) {
        return Stream.concat(planned.distinct(), Stream.of(WritingProject.adocent()));
    }

    private static Object task(String goal) {
        return goal.contains(":") ? new GoalTask(goal) : new LifecycleTask(goal);
    }

    private static Plugin effective(MavenProject project, MojoExecution execution) {
        Plugin declared = Optional.ofNullable(project.getPlugin(execution.getPlugin().getKey()))
            .orElse(execution.getPlugin());
        Plugin plugin = new Plugin();
        plugin.setGroupId(execution.getGroupId());
        plugin.setArtifactId(execution.getArtifactId());
        plugin.setVersion(execution.getVersion());
        plugin.setDependencies(declared.getDependencies());
        return plugin;
    }

    private static Plugin extension(Extension extension) {
        Plugin plugin = new Plugin();
        plugin.setGroupId(extension.getGroupId());
        plugin.setArtifactId(extension.getArtifactId());
        plugin.setVersion(extension.getVersion());
        return plugin;
    }
}
