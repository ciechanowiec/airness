package eu.ciechanowiec.airness.maven.java;

import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;
import org.apache.maven.model.Plugin;
import org.apache.maven.model.PluginExecution;
import org.apache.maven.project.MavenProject;
import org.codehaus.plexus.util.xml.Xpp3Dom;

/**
 * The package prefixes a module's shade configuration renames.
 *
 * <p>A relocation that replaces a package rather than prepending to it leaves no class name in the finished archive
 * that still names the library, so the configuration is read instead: a pattern that covers a class of an LGPL-only
 * dependency is a modified library whatever the archive holds.
 */
@UtilityClass
final class ShadeRelocations {

    private static final String SHADE = "org.apache.maven.plugins:maven-shade-plugin";
    private static final String SEPARATOR = "/";

    /**
     * Every relocation pattern of the module's shade plugin, slash-separated and ending in a separator.
     *
     * @param module the module
     * @return the prefixes, in configuration order
     */
    static List<String> of(MavenProject module) {
        return module.getBuildPlugins().stream().filter(plugin -> SHADE.equals(plugin.getKey()))
            .flatMap(ShadeRelocations::configurations)
            .flatMap(configuration -> children(configuration, "relocations"))
            .flatMap(relocations -> children(relocations, "relocation"))
            .flatMap(relocation -> children(relocation, "pattern"))
            .flatMap(pattern -> Optional.ofNullable(pattern.getValue()).stream()).filter(value -> !value.isBlank())
            .map(value -> value.strip().replace('.', '/'))
            .map(value -> value.endsWith(SEPARATOR) ? value : value + SEPARATOR)
            .distinct().toList();
    }

    private static Stream<Xpp3Dom> configurations(Plugin plugin) {
        return Stream.concat(
            Stream.of(plugin.getConfiguration()),
            plugin.getExecutions().stream().map(PluginExecution::getConfiguration)
        ).flatMap(configuration -> Optional.ofNullable(configuration).stream())
            .filter(Xpp3Dom.class::isInstance).map(Xpp3Dom.class::cast);
    }

    private static Stream<Xpp3Dom> children(Xpp3Dom parent, String name) {
        return Stream.of(parent.getChildren(name));
    }
}
