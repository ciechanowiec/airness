package eu.ciechanowiec.airness.maven.report;

import eu.ciechanowiec.airness.governance.report.ReportAdvisory;
import eu.ciechanowiec.airness.governance.report.ReportPackage;
import eu.ciechanowiec.airness.maven.npm.NpmReportInputs;
import eu.ciechanowiec.airness.maven.report.evidence.OsvScan;
import eu.ciechanowiec.airness.maven.report.evidence.ReportGraph;
import eu.ciechanowiec.airness.maven.report.evidence.ReportJson;
import eu.ciechanowiec.airness.maven.report.evidence.ReportLicenses;
import eu.ciechanowiec.airness.maven.report.evidence.ReportModule;
import eu.ciechanowiec.airness.maven.shipped.MavenLicenseMetadata;
import eu.ciechanowiec.airness.maven.shipped.MavenReportArtifacts;
import eu.ciechanowiec.airness.maven.shipped.NoticedPackages;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import org.apache.maven.project.MavenProject;
import org.apache.maven.project.ProjectBuilder;
import org.apache.maven.project.ProjectBuildingRequest;

/**
 * Requires complete current-invocation evidence before a module enters the aggregate report: the Maven
 * inventory, scan and SBOM, the npm inventory and SBOM of every node project the module declares, and what every
 * image its node projects built holds.
 *
 * <p>The inventory of a module that repackages its dependencies into a JAR agrees with the SBOM the
 * {@code shipped-sbom} goal rewrites for it: a dependency the archive leaves out has the {@code excluded} scope, and
 * what
 * the shipped dependencies carry inside the archive is listed as {@link CarriedReportInputs} describes. The tools that
 * serve the whole build, which {@link BuildTools} names, are listed under one module. What only the module's notices
 * name, such as a font it declares, is listed as {@link NoticedPackages} reads it.
 */
public final class ReportInputs {

    private final Instant started;
    private final OsvScan osv;
    private final Function<MavenProject, ImageReportInputs> images;
    private final MavenLicenseMetadata metadata;

    /**
     * Report inputs that must not predate this invocation, with advisories from the public OSV service.
     *
     * @param started when this Maven invocation started
     * @param builder Maven's model builder, which reads the published POM of an archive nested in a dependency
     * @param request the active model-building settings
     * @param log     where the findings of each image that await a fix are counted
     */
    public ReportInputs(
        Instant started, ProjectBuilder builder, ProjectBuildingRequest request, Consumer<String> log
    ) {
        this(
            started, OsvScan.of(OsvScan.PUBLIC), project -> ImageReportInputs.read(
                project, OsvScan.of(OsvScan.PUBLIC), log
            ),
            new MavenLicenseMetadata(builder, request)
        );
    }

    /**
     * Report inputs that must not predate this invocation, with advisories from the given OSV service.
     *
     * @param started when this Maven invocation started
     * @param osv     the OSV service that answers advisory queries
     * @param builder Maven's model builder, which reads the published POM of an archive nested in a dependency
     * @param request the active model-building settings
     */
    public ReportInputs(Instant started, OsvScan osv, ProjectBuilder builder, ProjectBuildingRequest request) {
        this(
            started, osv, project -> ImageReportInputs.read(
                project, osv, _ -> {
                    // The caller reads the report itself.
                }
            ), new MavenLicenseMetadata(builder, request)
        );
    }

    /**
     * Report inputs that must not predate this invocation, with the image inputs a given reader reads.
     *
     * @param started  when this Maven invocation started
     * @param osv      the OSV service that answers advisory queries
     * @param images   reads the image inputs of a module
     * @param metadata reads the published POM of an archive nested in a dependency
     */
    ReportInputs(
        Instant started, OsvScan osv, Function<MavenProject, ImageReportInputs> images, MavenLicenseMetadata metadata
    ) {
        this.started = started;
        this.osv = osv;
        this.images = images;
        this.metadata = metadata;
    }

    /**
     * Reads the report inputs every module's build wrote: its licenses, dependencies, bill of materials and evidence.
     * The tools that serve the whole build are listed once, under the module {@link BuildTools#owner} names.
     *
     * @param projects the modules, in the order Maven builds them
     * @param tools    the tools that serve the whole build
     * @return the modules' report inputs
     * @throws IllegalStateException when a module's evidence is incomplete
     */
    List<ReportModule> readAll(List<MavenProject> projects, BuildTools tools) {
        String owner = projects.isEmpty() ? "" : tools.owner(projects);
        return projects.stream().map(project -> this.module(project, tools, owner.equals(project.getId()))).toList();
    }

    @SneakyThrows
    private ReportModule module(MavenProject project, BuildTools tools, boolean owner) {
        Path build = Path.of(project.getBuild().getDirectory());
        Map<String, List<String>> licenses = ReportLicenses.read(
            build.resolve("airness/compliance/licenses.json"),
            this.started
        );
        List<ReportPackage> dependencies = MavenReportArtifacts.dependencies(project, licenses);
        ReportSbom.require(project.getId(), build, this.started, dependencies);
        CarriedReportInputs carried = CarriedReportInputs.read(project, this.metadata, dependencies);
        ImageReportInputs shipped = this.images.apply(project);
        NpmReportInputs npm = NpmReportInputs.read(project, this.started, this.osv, shipped.language());
        List<ReportPackage> resolved = npm.packages(
            Stream.of(
                dependencies, carried.packages(), PluginReportInputs.read(project, build, this.started),
                owner ? tools.packages(project.getId()) : List.<ReportPackage>of()
            ).flatMap(List::stream).toList()
        );
        List<ReportPackage> packages = Stream.concat(
            resolved.stream(), NoticedPackages.read(project.getId(), build, resolved).stream()
        ).toList();
        Path scan = build.resolve("dependency-check-report.json");
        List<ReportAdvisory> advisories = ReportVulnerabilities.read(scan, this.started);
        List<ReportAdvisory> runtimes = PackageExceptions.judged(
            project, shipped.own(), owner ? tools.findings(this.osv) : List.of(), tools.answers()
        );
        List<ReportAdvisory> all = Stream.of(advisories, npm.advisories(), shipped.system(), runtimes)
            .flatMap(List::stream).toList();
        String documents = ReportJson.encode(
            Stream.concat(ReportJson.parse(npm.documents()).valueStream(), shipped.documents().stream()).toList()
        );
        Map<String, String> evidence = Map.of(
            ReportModule.NVD_STATE, ReportVulnerabilities.state(scan),
            "Graph", ReportJson.encode(
                npm.graph(
                    ReportGraph.joined(
                        List.of(ReportGraph.project(project), PluginReportInputs.graph(build), carried.graph())
                    )
                )
            ),
            NpmReportInputs.DOCUMENTS, documents
        );
        return new ReportModule(
            project.getId(), packages, all, evidence, shipped.needed(all), shipped.packages(), shipped.shipped()
        );
    }
}
