package eu.ciechanowiec.airness.maven.report;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import eu.ciechanowiec.airness.governance.report.LicenseExpression;
import eu.ciechanowiec.airness.governance.report.ReportAdvisory;
import eu.ciechanowiec.airness.governance.report.ReportPackage;
import eu.ciechanowiec.airness.governance.report.ReportUse;
import eu.ciechanowiec.airness.maven.npm.NpmEvidence;
import eu.ciechanowiec.airness.maven.npm.NpmReportInputs;
import eu.ciechanowiec.airness.maven.report.evidence.OsvScan;
import eu.ciechanowiec.airness.maven.report.evidence.ReportGraph;
import eu.ciechanowiec.airness.maven.report.evidence.ReportJson;
import eu.ciechanowiec.airness.maven.report.evidence.ReportLicenses;
import eu.ciechanowiec.airness.maven.report.evidence.ReportModule;
import eu.ciechanowiec.airness.maven.shipped.EmbeddedComponents;
import eu.ciechanowiec.airness.maven.shipped.MavenLicenseMetadata;
import eu.ciechanowiec.airness.maven.shipped.MavenReportArtifacts;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import org.apache.maven.artifact.Artifact;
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
 * each component a shipped dependency carries inside the archive, a Ruby gem or an archive nested in a Maven
 * repository's layout, is a production package of its own, which the dependency that carries it depends on, with the
 * legal files it carries and, for a nested archive, the licenses its published POM declares. A carried archive that
 * is a dependency the module resolved is that dependency, so it is not listed twice.
 */
public final class ReportInputs {

    /**
     * The evidence key, and the provenance fact, under which the tools that listed the shipped images are named.
     */
    static final String IMAGE_LISTER = "Image package lister";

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
     */
    public ReportInputs(Instant started, ProjectBuilder builder, ProjectBuildingRequest request) {
        this(started, OsvScan.of(OsvScan.PUBLIC), builder, request);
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
            started, osv, project -> ImageReportInputs.read(project, osv), new MavenLicenseMetadata(builder, request)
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
     * Reads the report inputs a module's build wrote: its licenses, dependencies, bill of materials and
     * evidence.
     *
     * @param project the module
     * @return the module's report inputs
     * @throws IllegalStateException when the module's bill of materials is not CycloneDX evidence
     */
    @SneakyThrows
    public ReportModule read(MavenProject project) {
        Path build = Path.of(project.getBuild().getDirectory());
        Map<String, List<String>> licenses = ReportLicenses.read(
            build.resolve("airness/compliance/licenses.json"),
            this.started
        );
        List<ReportPackage> dependencies = MavenReportArtifacts.dependencies(project, licenses);
        Path bom = build.resolve("bom.json");
        JsonNode parsed = ReportJson.read(bom);
        ReportLicenses.current(
            Files.getLastModifiedTime(bom, LinkOption.NOFOLLOW_LINKS).toInstant().toString(), this.started
        );
        String sbom = Files.readString(bom);
        if (!NpmEvidence.CYCLONEDX.equals(parsed.path(NpmEvidence.FORMAT).asText())) {
            throw new IllegalStateException("Invalid CycloneDX evidence for " + project.getId());
        }
        ReportSbom.validate(parsed, dependencies);
        Map<String, List<EmbeddedComponents.Embedded>> carried = this.carried(project);
        Map<String, String> references = references(carried, dependencies);
        List<ReportPackage> embedded = embedded(project, carried, references);
        ImageReportInputs shipped = this.images.apply(project);
        NpmReportInputs npm = NpmReportInputs.read(project, this.started, this.osv, shipped.language());
        List<ReportPackage> packages = npm.packages(
            Stream.of(dependencies, embedded, this.tools(project, build)).flatMap(List::stream).toList()
        );
        Path scan = build.resolve("dependency-check-report.json");
        List<ReportAdvisory> advisories = ReportVulnerabilities.read(
            scan, this.started, project.getId(),
            ReportVulnerabilities.harnessNotes(build.resolve("airness/plugin-inputs"))
        );
        List<ReportAdvisory> all = Stream.of(advisories, npm.advisories(), shipped.system())
            .flatMap(List::stream).toList();
        String documents = ReportJson.encode(
            Stream.concat(ReportJson.parse(npm.documents()).valueStream(), shipped.documents().stream()).toList()
        );
        // The tools that listed the shipped images, empty for a module that ships none.
        Map<String, String> evidence = Map.of(
            "SBOM", sbom,
            "SBOM SHA-256", ReportJson.hash(sbom), "Scanner SHA-256", ReportJson.hash(Files.readString(scan)),
            "Scan date", ReportJson.read(scan).path("projectInfo").path("reportDate").asText(),
            "Graph", ReportJson.encode(npm.graph(graph(project, build, carried, references))),
            NpmReportInputs.DOCUMENTS, documents, IMAGE_LISTER, String.join(", ", shipped.listers())
        );
        return new ReportModule(project.getId(), packages, all, evidence, shipped.needed(all), shipped.packages());
    }

    // The module's dependency graph, its build tools' and the edges from each shipped dependency to what it carries.
    private static Map<String, List<String>> graph(
        MavenProject project, Path build, Map<String, List<EmbeddedComponents.Embedded>> carried,
        Map<String, String> references
    ) {
        Path file = build.resolve("airness/plugin-inputs/report-inventory.json");
        Stream<Map.Entry<String, List<String>>> tools = Files.exists(file)
            ? ReportJson.read(file).path("dependencies").properties().stream().map(
                entry -> Map.entry(
                    entry.getKey(),
                    entry.getValue().valueStream().map(JsonNode::asText).toList()
                )
            ) : Stream.empty();
        Stream<Map.Entry<String, List<String>>> inside = carried.entrySet().stream()
            .filter(entry -> !entry.getValue().isEmpty()).map(
                entry -> Map.entry(
                    entry.getKey(), entry.getValue().stream().map(component -> reference(component, references))
                        .distinct().sorted().toList()
                )
            );
        return Stream.of(ReportGraph.project(project).entrySet().stream(), tools, inside).flatMap(edges -> edges)
            .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue, ReportGraph::union));
    }

    // What each dependency the finished archive of a repackaging module ships carries inside it, by the dependency's
    // identity, as the shipped SBOM lists it.
    private Map<String, List<EmbeddedComponents.Embedded>> carried(MavenProject project) {
        if (!MavenReportArtifacts.repackaged(project)) {
            return Map.of();
        }
        // The archive Maven holds against the project artifact is the finished one, whichever plugin repackaged it.
        Path finished = Optional.ofNullable(project.getArtifact()).map(Artifact::getFile).map(File::toPath)
            .orElseGet(() -> Path.of(project.getBuild().getDirectory(), project.getBuild().getFinalName() + ".jar"));
        if (!Files.isRegularFile(finished, LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalStateException("Missing finished archive " + finished + " of " + project.getId());
        }
        return this.metadata.licensed(
            EmbeddedComponents.carried(project, MavenReportArtifacts.shipped(project), finished)
        );
    }

    // Each carried component by its reference, or by the coordinate of the dependency it is.
    private static Map<String, String> references(
        Map<String, List<EmbeddedComponents.Embedded>> carried, List<ReportPackage> dependencies
    ) {
        return carried.values().stream().flatMap(List::stream).collect(
            Collectors.toUnmodifiableMap(
                EmbeddedComponents.Embedded::reference, component -> identity(component, dependencies),
                (first, _) -> first
            )
        );
    }

    // The coordinate of the dependency a carried component is, or the component's own reference when it is none.
    private static String identity(EmbeddedComponents.Embedded component, List<ReportPackage> dependencies) {
        return dependencies.stream().map(ReportPackage::coordinate).filter(coordinate -> same(coordinate, component))
            .findFirst().orElse(component.reference());
    }

    private static String reference(EmbeddedComponents.Embedded component, Map<String, String> references) {
        return references.getOrDefault(component.reference(), component.reference());
    }

    // The carried components that are no dependency of the module, each once, in the order of their references.
    private static List<ReportPackage> embedded(
        MavenProject project, Map<String, List<EmbeddedComponents.Embedded>> carried, Map<String, String> references
    ) {
        return carried.values().stream().flatMap(List::stream)
            .filter(component -> component.reference().equals(reference(component, references)))
            .collect(
                Collectors.toMap(
                    EmbeddedComponents.Embedded::reference, component -> embedded(project, component),
                    (first, _) -> first, TreeMap::new
                )
            ).values().stream().toList();
    }

    // A carried component ships with the product, under each alternative its licenses declare, with the legal files
    // it carries.
    private static ReportPackage embedded(MavenProject project, EmbeddedComponents.Embedded component) {
        return new ReportPackage(
            component.reference(), component.licenses().stream().map(LicenseExpression::alternatives)
                .flatMap(List::stream).distinct().toList(),
            List.of(new ReportUse(project.getId(), ReportUse.PRODUCTION, "Transitive")), component.notices()
        );
    }

    // Whether a dependency's coordinate names the Maven group, artifact and version of a carried component.
    private static boolean same(String coordinate, EmbeddedComponents.Embedded component) {
        String[] parts = coordinate.split(":", -1);
        return parts[0].equals(component.group()) && parts[1].equals(component.name())
            && parts[parts.length - 1].equals(component.version());
    }

    @SneakyThrows
    private List<ReportPackage> tools(MavenProject project, Path build) {
        Path path = build.resolve("airness/plugin-inputs/report-inventory.json");
        boolean required = project.getBuildPlugins().stream().flatMap(plugin -> plugin.getExecutions().stream())
            .anyMatch(execution -> execution.getGoals().contains("plugin-inputs"));
        if (required && !Files.exists(path)) {
            throw new IllegalStateException("Missing current build-tool license inventory: " + path);
        }
        if (!Files.exists(path)) {
            return List.of();
        }
        JsonNode document = ReportJson.read(path);
        ReportLicenses.current(ReportJson.required(document, "generatedAt"), this.started);
        JsonNode packages = document.path("packages");
        if (!packages.isArray()) {
            throw new IllegalStateException("Malformed build-tool license inventory: " + path);
        }
        return List.copyOf(Arrays.asList(new ObjectMapper().treeToValue(packages, ReportPackage[].class)));
    }
}
