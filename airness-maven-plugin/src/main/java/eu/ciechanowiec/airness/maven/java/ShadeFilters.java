package eu.ciechanowiec.airness.maven.java;

import eu.ciechanowiec.airness.maven.shipped.ShadeArtifacts;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;
import org.apache.maven.model.Plugin;
import org.apache.maven.model.PluginExecution;
import org.apache.maven.project.MavenProject;
import org.codehaus.plexus.util.xml.Xpp3Dom;
import org.jspecify.annotations.Nullable;

/**
 * The patterns each shade configuration of a module excludes from every artifact it repackages.
 *
 * <p>Maven has already merged the inherited configuration into what is read here, the plugin's own into each
 * execution, so a project's filter that took the place of the inherited one shows as excludes that are missing.
 */
@UtilityClass
public final class ShadeFilters {

    /**
     * The key Maven names the shade plugin by.
     */
    static final String SHADE = ShadeArtifacts.SHADE;
    private static final String EVERY_ARTIFACT = "*:*";

    /**
     * Gives the excludes of the filters that apply to every artifact, per configuration of the module's shade plugin.
     *
     * @param module the module
     * @return the excludes, keyed by "plugin configuration" or by the execution id, in declaration order; empty when
     *         the module does not declare the shade plugin
     */
    public static Map<String, List<String>> of(MavenProject module) {
        Map<String, List<String>> configurations = new LinkedHashMap<>();
        module.getBuildPlugins().stream().filter(plugin -> SHADE.equals(plugin.getKey())).forEach(
            plugin -> configurations(plugin).forEach(
                (label, configuration) -> configurations.put(label, excludes(configuration))
            )
        );
        return configurations;
    }

    private static Map<String, Xpp3Dom> configurations(Plugin plugin) {
        Map<String, Xpp3Dom> configurations = new LinkedHashMap<>();
        dom(plugin.getConfiguration()).ifPresent(
            configuration -> configurations.put("plugin configuration", configuration)
        );
        for (PluginExecution execution : plugin.getExecutions()) {
            dom(execution.getConfiguration()).ifPresent(
                configuration -> configurations.put("execution " + execution.getId(), configuration)
            );
        }
        return configurations;
    }

    private static List<String> excludes(Xpp3Dom configuration) {
        return children(configuration, "filters").flatMap(filters -> children(filters, "filter"))
            .filter(filter -> children(filter, "artifact").anyMatch(artifact -> EVERY_ARTIFACT.equals(text(artifact))))
            .flatMap(filter -> children(filter, "excludes")).flatMap(excludes -> children(excludes, "exclude"))
            .map(ShadeFilters::text).filter(value -> !value.isEmpty()).toList();
    }

    private static Optional<Xpp3Dom> dom(@Nullable Object configuration) {
        return Optional.ofNullable(configuration).filter(Xpp3Dom.class::isInstance).map(Xpp3Dom.class::cast);
    }

    private static Stream<Xpp3Dom> children(Xpp3Dom parent, String name) {
        return Stream.of(parent.getChildren(name));
    }

    private static String text(Xpp3Dom node) {
        return Optional.ofNullable(node.getValue()).map(String::strip).orElse("");
    }
}
