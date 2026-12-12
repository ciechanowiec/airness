package eu.ciechanowiec.airness.maven.java;

import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;
import org.apache.maven.model.Plugin;
import org.apache.maven.model.PluginExecution;
import org.apache.maven.project.MavenProject;
import org.codehaus.plexus.util.xml.Xpp3Dom;

/**
 * Whether a module packages an application: an archive whose manifest names the class {@code java -jar} starts.
 *
 * <p>The jar and assembly plugins write it from {@code <archive><manifest><mainClass>} or from the main class entry
 * of {@code <archive><manifestEntries>}, and the shade plugin from the {@code <mainClass>} or the main class entry of
 * its manifest transformer. A configuration of any of those plugins that names a class
 * there, at the plugin or in an execution, makes the module an application, which declares no public interface.
 */
@UtilityClass
final class MainClassDeclaration {

    private static final Set<String> PACKAGING = Set.of(
        ShadeFilters.SHADE, "org.apache.maven.plugins:maven-assembly-plugin",
        "org.apache.maven.plugins:maven-jar-plugin"
    );
    private static final Set<String> NAMES = Set.of("mainClass", "Main-Class");

    /**
     * Whether the module's archive names a main class in its manifest.
     *
     * @param module the module
     * @return whether a packaging plugin of the module names one
     */
    static boolean declared(MavenProject module) {
        return module.getBuildPlugins().stream().filter(plugin -> PACKAGING.contains(plugin.getKey()))
            .flatMap(MainClassDeclaration::configurations).anyMatch(MainClassDeclaration::namesMainClass);
    }

    private static Stream<Xpp3Dom> configurations(Plugin plugin) {
        return Stream.concat(
            Stream.of(plugin.getConfiguration()),
            plugin.getExecutions().stream().map(PluginExecution::getConfiguration)
        ).flatMap(configuration -> Optional.ofNullable(configuration).stream())
            .filter(Xpp3Dom.class::isInstance).map(Xpp3Dom.class::cast);
    }

    private static boolean namesMainClass(Xpp3Dom element) {
        boolean named = NAMES.contains(element.getName())
            && Optional.ofNullable(element.getValue()).filter(value -> !value.isBlank()).isPresent();
        return named || Stream.of(element.getChildren()).anyMatch(MainClassDeclaration::namesMainClass);
    }
}
