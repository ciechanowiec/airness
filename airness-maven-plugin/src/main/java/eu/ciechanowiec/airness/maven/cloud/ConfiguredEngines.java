package eu.ciechanowiec.airness.maven.cloud;

import com.fasterxml.jackson.databind.JsonNode;
import eu.ciechanowiec.airness.governance.Repository;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The versions of AWS services a configuration names, and the ones only a deployment knows.
 *
 * @param versions every version read
 * @param unread   every version that can't be read before a deployment, one line each
 */
public record ConfiguredEngines(List<EngineVersion> versions, List<String> unread) {

    // A version, or a Lambda runtime.
    private static final Pattern VERSION = Pattern.compile("[a-z]*\\d[\\w.]*|provided(?:\\.\\w+)?");
    private static final Pattern AUTOMATIC = Pattern.compile("(?:terraform|.+\\.auto)\\.tfvars(?:\\.json)?");
    private static final Pattern SET = Pattern.compile("(?m)^[ \\t{,]*\"?(?<name>[A-Za-z_][\\w-]*)\"?[ \\t]*[=:]");
    private static final String FALSE = "false";
    private static final String UPGRADES = "auto_minor_version_upgrade";

    /**
     * Copies both lists, so the reading cannot change after it was made.
     *
     * @param versions every version read
     * @param unread   every version that can't be read
     */
    public ConfiguredEngines {
        versions = List.copyOf(versions);
        unread = List.copyOf(unread);
    }

    /**
     * Reads what {@code tofu show -config -json} printed for one root module.
     *
     * @param module        the root module, relative to the repository root
     * @param configuration the configuration
     * @param set           the variables a file OpenTofu reads by itself sets, as {@link #assignedVariables} finds them
     * @param sources       the text of the modules
     * @return the versions its resources and the resources of the modules it calls name
     */
    public static ConfiguredEngines read(
        Path module, JsonNode configuration, Set<String> set, ModuleSources sources
    ) {
        List<EngineVersion> versions = new ArrayList<>();
        List<String> unread = new ArrayList<>();
        ModuleScope.root(configuration.path("root_module"), set, sources).all().forEach(
            scope -> scope.module().path("resources").valueStream()
                .filter(resource -> "managed".equals(resource.path("mode").asText()))
                .forEach(
                    resource -> AwsResource.of(resource.path("type").asText())
                        .filter(kind -> resource.path("expressions").has(kind.version()))
                        .ifPresent(
                            kind -> {
                                String location = location(module, scope, resource);
                                version(kind, scope, resource, location).ifPresentOrElse(
                                    versions::add, () -> unread.add(location + ": " + kind.version())
                                );
                            }
                        )
                )
        );
        return new ConfiguredEngines(versions, unread);
    }

    /**
     * Joins the readings of several root modules.
     *
     * @param readings the readings
     * @return one reading that holds them all
     */
    public static ConfiguredEngines joined(Collection<ConfiguredEngines> readings) {
        return new ConfiguredEngines(
            readings.stream().flatMap(reading -> reading.versions().stream()).toList(),
            readings.stream().flatMap(reading -> reading.unread().stream()).toList()
        );
    }

    /**
     * The variables the committed files OpenTofu reads by itself set in a module, whose defaults therefore don't hold.
     *
     * @param module the directory of the module
     * @param files  the committed files
     * @return the names, with those of the attributes inside their values
     */
    public static Set<String> assignedVariables(Path module, Collection<Path> files) {
        return files.stream()
            .filter(file -> module.equals(file.getParent()))
            .filter(file -> AUTOMATIC.matcher(String.valueOf(file.getFileName())).matches())
            .map(file -> Repository.readText(file).orElse(""))
            .flatMap(text -> SET.matcher(text).results().map(match -> match.group("name")))
            .collect(Collectors.toUnmodifiableSet());
    }

    private static Optional<EngineVersion> version(
        AwsResource kind, ModuleScope scope, JsonNode resource, String location
    ) {
        JsonNode expressions = resource.path("expressions");
        Optional<String> engine = expressions.has(kind.engine())
            ? scope.value(kind.engine(), expressions) : Optional.of(kind.standard());
        return engine.map(kind.engines()::get).flatMap(
            held -> scope.value(kind.version(), expressions).filter(version -> VERSION.matcher(version).matches())
                .map(
                    version -> new EngineVersion(
                        held, version, location,
                        AwsResource.majorAlone(resource.path("type").asText()) && upgraded(scope, expressions)
                    )
                )
        );
    }

    // Whether RDS upgrades the minor version by itself, which it does unless the configuration says otherwise. A
    // value only a deployment knows may say so.
    private static boolean upgraded(ModuleScope scope, JsonNode expressions) {
        return !expressions.has(UPGRADES)
            || scope.value(UPGRADES, expressions).filter(value -> !FALSE.equals(value)).isPresent();
    }

    private static String location(Path module, ModuleScope scope, JsonNode resource) {
        return Stream.of(module.toString().replace('\\', '/'), scope.address() + resource.path("address").asText())
            .filter(part -> !part.isEmpty())
            .collect(Collectors.joining(": "));
    }
}
