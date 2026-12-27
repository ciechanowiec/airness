package eu.ciechanowiec.airness.maven.shipped;

import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;
import org.apache.maven.artifact.Artifact;
import org.apache.maven.artifact.DefaultArtifact;
import org.apache.maven.artifact.handler.DefaultArtifactHandler;
import org.apache.maven.model.Plugin;
import org.apache.maven.project.MavenProject;
import org.codehaus.plexus.util.xml.Xpp3Dom;

/**
 * What the Spring Boot plugin adds to the archive it repackages that no dependency of the module names: the classes
 * of its loader and, unless {@code includeTools} is off, the JAR mode tools it nests under {@code BOOT-INF/lib/}.
 *
 * <p>Both come from the plugin, at the plugin's own version, so they are read from the plugin rather than from the
 * module's dependencies.
 */
@UtilityClass
public final class BootLauncher {

    /**
     * The group of the Spring Boot artifacts.
     */
    public static final String GROUP = "org.springframework.boot";

    /**
     * The key Maven names the Spring Boot plugin by.
     */
    public static final String PLUGIN = GROUP + ":spring-boot-maven-plugin";

    /**
     * The goal that turns a module's archive into an executable one.
     */
    public static final String GOAL = "repackage";

    private static final String TOOLS = "includeTools";
    private static final String JAR = "jar";

    /**
     * The artifacts the plugin adds to the module's archive.
     *
     * @param module the module
     * @return the loader and the tools, none for a module whose archive the plugin does not repackage
     */
    static List<Artifact> artifacts(MavenProject module) {
        return plugins(module).flatMap(
            plugin -> {
                List<BootSelection> repackaging = repackaging(plugin).toList();
                Stream<String> names = Stream.of("spring-boot-loader").filter(_ -> !repackaging.isEmpty());
                Stream<String> tools = Stream.of("spring-boot-jarmode-tools")
                    .filter(_ -> repackaging.stream().anyMatch(each -> each.enabled(TOOLS, true)));
                return Stream.concat(names, tools).map(name -> artifact(plugin, name));
            }
        ).toList();
    }

    /**
     * What the plugin nests in the module's archive, by each execution that repackages it.
     *
     * @param module the module
     * @return the selections, none for a module whose archive the plugin does not repackage
     */
    static List<BootSelection> selections(MavenProject module) {
        return plugins(module).flatMap(BootLauncher::repackaging).toList();
    }

    private static Stream<Plugin> plugins(MavenProject module) {
        return module.getBuildPlugins().stream().filter(plugin -> PLUGIN.equals(plugin.getKey()));
    }

    // A plugin without an execution repackages from the command line, with the configuration the plugin itself has.
    private static Stream<BootSelection> repackaging(Plugin plugin) {
        Stream<Optional<Object>> configurations = plugin.getExecutions().isEmpty()
            ? Stream.of(Optional.ofNullable(plugin.getConfiguration()))
            : plugin.getExecutions().stream().filter(execution -> execution.getGoals().contains(GOAL))
                .map(execution -> Optional.ofNullable(execution.getConfiguration()));
        return configurations.map(
            configuration -> configuration.filter(Xpp3Dom.class::isInstance).map(Xpp3Dom.class::cast)
                .orElseGet(() -> new Xpp3Dom("configuration"))
        ).map(BootSelection::new).filter(selection -> !selection.enabled("skip", false));
    }

    private static Artifact artifact(Plugin plugin, String name) {
        return new DefaultArtifact(
            GROUP, name, plugin.getVersion(), Artifact.SCOPE_RUNTIME, JAR, "", new DefaultArtifactHandler(JAR)
        );
    }
}
