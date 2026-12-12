package eu.ciechanowiec.airness.maven.report.evidence;

import eu.ciechanowiec.airness.governance.content.Download;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;
import org.apache.maven.model.PluginExecution;
import org.apache.maven.project.MavenProject;
import org.codehaus.plexus.util.xml.Xpp3Dom;

/**
 * The files a module's build downloads with the download plugin.
 *
 * <p>Each execution of the {@code wget} goal downloads one file from its {@code <url>} and writes it under its
 * {@code <outputFileName>}, or, when it names none, under the last segment of the address's path, as the plugin does.
 * Maven has already merged the plugin's own configuration into each execution, and a configuration the plugin
 * declares without an execution downloads nothing.
 */
@UtilityClass
public final class DownloadExecutions {

    private static final String PLUGIN = "io.github.download-maven-plugin:download-maven-plugin";
    private static final String GOAL = "wget";

    /**
     * The files the module's build downloads.
     *
     * @param module the module
     * @return each download, with where the module declares its provenance, in declaration order
     */
    public static List<Download> of(MavenProject module) {
        return module.getBuildPlugins().stream().filter(plugin -> PLUGIN.equals(plugin.getKey()))
            .flatMap(plugin -> plugin.getExecutions().stream())
            .filter(execution -> execution.getGoals().contains(GOAL))
            .flatMap(execution -> download(module, execution).stream()).toList();
    }

    private static Optional<Download> download(MavenProject module, PluginExecution execution) {
        Optional<Xpp3Dom> configuration = Optional.ofNullable(execution.getConfiguration())
            .filter(Xpp3Dom.class::isInstance).map(Xpp3Dom.class::cast);
        return configuration.flatMap(dom -> value(dom, "url")).flatMap(
            url -> configuration.flatMap(dom -> value(dom, "outputFileName")).or(() -> lastSegment(url))
                .map(name -> Download.of(module.getBasedir().toPath(), url, name))
        );
    }

    private static Optional<String> value(Xpp3Dom configuration, String name) {
        return Stream.of(configuration.getChildren(name)).findFirst()
            .flatMap(child -> Optional.ofNullable(child.getValue())).map(String::strip)
            .filter(value -> !value.isEmpty());
    }

    private static Optional<String> lastSegment(String url) {
        String path = url.split("[?#]", -1)[0];
        return Optional.of(path.substring(path.lastIndexOf('/') + 1)).filter(name -> !name.isEmpty());
    }
}
