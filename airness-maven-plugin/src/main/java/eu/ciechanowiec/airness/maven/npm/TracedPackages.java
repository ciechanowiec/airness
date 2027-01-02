package eu.ciechanowiec.airness.maven.npm;

import com.fasterxml.jackson.databind.JsonNode;
import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.maven.node.project.NodeManifests;
import eu.ciechanowiec.airness.maven.report.evidence.ReportJson;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;

/**
 * The packages a Next.js build copied into its standalone output although only development dependencies bring them.
 *
 * <p>Next.js traces what the files it ships require. Where it ships the tests of a package, it follows them to packages
 * no product needs, and their code ships while the notices, which list what the production dependencies reach, don't
 * name them. A package of which the trace kept the manifest alone ships no code.
 */
@UtilityClass
final class TracedPackages {

    /**
     * Finds them.
     *
     * @param outputs  the standalone outputs of the builds
     * @param packages the packages the node project resolves
     * @return the offences, each naming an output and a package
     */
    static Findings in(Collection<Path> outputs, Collection<NpmPackage> packages) {
        Set<String> unnoticed = packages.stream().filter(entry -> !entry.production())
            .map(entry -> entry.name() + '@' + entry.version()).collect(Collectors.toUnmodifiableSet());
        return new Findings(
            "Keep a package only development dependencies bring out of the standalone output, since the third-party"
                + " notices don't name it. Next.js followed a file it ships to the package, such as a test of another"
                + " package: leave that file out with outputFileTracingExcludes in the Next.js configuration, as in"
                + " { '/*': ['node_modules/**/test/**'] }",
            outputs.stream().filter(Files::isDirectory).flatMap(
                output -> shipped(output).filter(unnoticed::contains).sorted()
                    .map(name -> output + " ships " + name + ", which only a development dependency brings")
            ).toList()
        );
    }

    // Every package the output holds a file of beside its manifest, by name and version.
    @SneakyThrows
    private static Stream<String> shipped(Path output) {
        try (Stream<Path> files = Files.walk(output)) {
            Map<Path, List<Path>> held = files.filter(Files::isRegularFile)
                .filter(file -> modules(output.relativize(file)) >= 0)
                .collect(Collectors.groupingBy(file -> directory(output, file)));
            return held.entrySet().stream()
                .filter(entry -> entry.getValue().stream().anyMatch(file -> !manifest(entry.getKey()).equals(file)))
                .map(Map.Entry::getKey).map(TracedPackages::manifest).filter(Files::isRegularFile)
                .map(ReportJson::read).map(TracedPackages::named).distinct().toList().stream();
        }
    }

    private static int modules(Path file) {
        List<String> names = names(file);
        int last = names.lastIndexOf(NodeManifests.MODULES);
        // A file directly in node_modules, such as pnpm's own records, belongs to no package.
        return last + 2 < names.size() ? last : -1;
    }

    // A scope is a directory above the package's own.
    private static Path directory(Path output, Path file) {
        Path relative = output.relativize(file);
        int name = modules(relative) + 1;
        int depth = relative.getName(name).toString().startsWith("@") ? 2 : 1;
        return output.resolve(relative.subpath(0, Math.min(name + depth, relative.getNameCount() - 1)));
    }

    private static List<String> names(Path file) {
        return Stream.iterate(0, index -> index < file.getNameCount(), index -> index + 1)
            .map(file::getName).map(Path::toString).toList();
    }

    private static Path manifest(Path directory) {
        return directory.resolve(NodeManifests.MANIFEST);
    }

    private static String named(JsonNode manifest) {
        return manifest.path("name").asText() + '@' + manifest.path("version").asText();
    }
}
