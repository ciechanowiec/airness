package eu.ciechanowiec.airness.maven.report;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import eu.ciechanowiec.airness.governance.report.ReportPackage;
import eu.ciechanowiec.airness.governance.report.ReportUse;
import eu.ciechanowiec.airness.maven.report.evidence.CycloneDx;
import eu.ciechanowiec.airness.maven.report.evidence.ReportGraph;
import eu.ciechanowiec.airness.maven.report.evidence.ReportJson;
import eu.ciechanowiec.airness.maven.report.evidence.ReportLicenses;
import eu.ciechanowiec.airness.maven.shipped.MavenReportArtifacts;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;
import org.apache.maven.RepositoryUtils;
import org.apache.maven.project.MavenProject;
import org.eclipse.aether.artifact.Artifact;

/**
 * Publishes licenses for exactly the tool artifacts handed to the vulnerability scanner, and reads them back for the
 * compliance report.
 */
@UtilityClass
final class PluginReportInputs {

    private static final String INVENTORY = "report-inventory.json";
    private static final String GENERATED = "generatedAt";

    static void write(Path directory, Collection<PluginResolution> resolutions, MavenReportArtifacts reader) {
        List<ReportPackage> packages = resolutions.stream().flatMap(
            resolution -> resolution.artifacts().stream()
                .map(
                    artifact -> Map.entry(
                        artifact, new ReportUse(
                            resolution.module(), "build",
                            artifact.equals(resolution.root()) ? "Direct" : "Transitive"
                        )
                    )
                )
        ).collect(Collectors.groupingBy(Map.Entry::getKey)).entrySet().stream()
            .map(entry -> described(entry, reader)).toList();
        Map<String, List<String>> graph = resolutions.stream().flatMap(
            resolution -> resolution.dependencies().entrySet().stream()
        ).collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue, ReportGraph::union));
        ReportJson.write(
            directory.resolve(INVENTORY),
            Map.of(GENERATED, Instant.now().toString(), "packages", packages, CycloneDx.DEPENDENCIES, graph)
        );
    }

    private static ReportPackage described(
        Map.Entry<Artifact, List<Map.Entry<Artifact, ReportUse>>> entry,
        MavenReportArtifacts reader
    ) {
        List<ReportUse> uses = entry.getValue().stream().map(Map.Entry::getValue).distinct().toList();
        ReportPackage initial = reader.tool(RepositoryUtils.toArtifact(entry.getKey()), uses.getFirst().module());
        return new ReportPackage(initial.coordinate(), initial.licenses(), uses, initial.notices());
    }

    /**
     * The build tools a module's build published.
     *
     * @param project the module
     * @param build   the module's build directory
     * @param started when this Maven invocation started, which the inventory must postdate
     * @return the tools, none for a module that binds no tool scan
     * @throws IllegalStateException when a module that binds the tool scan published none, or a malformed or stale one
     */
    @SneakyThrows
    static List<ReportPackage> read(MavenProject project, Path build, Instant started) {
        Path path = inventory(build);
        boolean required = project.getBuildPlugins().stream().flatMap(plugin -> plugin.getExecutions().stream())
            .anyMatch(execution -> execution.getGoals().contains("plugin-inputs"));
        if (required && !Files.exists(path)) {
            throw new IllegalStateException("Missing current build-tool license inventory: " + path);
        }
        if (!Files.exists(path)) {
            return List.of();
        }
        JsonNode document = ReportJson.read(path);
        ReportLicenses.current(ReportJson.required(document, GENERATED), started);
        JsonNode packages = document.path("packages");
        if (!packages.isArray()) {
            throw new IllegalStateException("Malformed build-tool license inventory: " + path);
        }
        return List.copyOf(Arrays.asList(new ObjectMapper().treeToValue(packages, ReportPackage[].class)));
    }

    /**
     * The edges among the build tools a module's build published.
     *
     * @param build the module's build directory
     * @return the edges, none for a module that published no tools
     */
    static Map<String, List<String>> graph(Path build) {
        Path path = inventory(build);
        return Files.exists(path) ? ReportJson.read(path).path(CycloneDx.DEPENDENCIES).properties().stream().collect(
            Collectors.toUnmodifiableMap(
                Map.Entry::getKey, entry -> entry.getValue().valueStream().map(JsonNode::asText).toList()
            )
        ) : Map.of();
    }

    private static Path inventory(Path build) {
        return build.resolve("airness/plugin-inputs").resolve(INVENTORY);
    }
}
