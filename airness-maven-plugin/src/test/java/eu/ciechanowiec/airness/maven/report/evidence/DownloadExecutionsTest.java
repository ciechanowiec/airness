package eu.ciechanowiec.airness.maven.report.evidence;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.governance.content.Download;
import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.apache.maven.model.Build;
import org.apache.maven.model.Model;
import org.apache.maven.model.Plugin;
import org.apache.maven.model.PluginExecution;
import org.apache.maven.project.MavenProject;
import org.codehaus.plexus.util.xml.Xpp3Dom;
import org.junit.jupiter.api.Test;

/**
 * The files a module's build downloads are read from the wget executions of the download plugin.
 */
class DownloadExecutionsTest {

    private static final String URL = "url";
    private static final Path MODULE = Path.of("work", "models");
    private static final String DETECTION = "https://models.example/v1/det.onnx";
    // An address that carries a credential in its user information and in its query.
    private static final String GUARDED = "https://" + "reader" + ":" + "hidden" + "@models.example/v1/rec.onnx"
        + "?" + "key" + "=" + "hidden" + "#top";

    @Test
    void readsTheAddressAndTheNameOfEachWgetExecution() {
        Plugin download = plugin("io.github.download-maven-plugin");
        download.addExecution(wget(Map.of(URL, DETECTION, "outputFileName", "detection.onnx")));
        download.addExecution(wget(Map.of(URL, GUARDED)));
        assertEquals(
            List.of(
                new Download(DETECTION, MODULE.resolve("src/main/downloads/detection.onnx")),
                new Download("https://models.example/v1/rec.onnx", MODULE.resolve("src/main/downloads/rec.onnx"))
            ),
            DownloadExecutions.of(module(download)),
            "the address keeps no user information, query or fragment, which may carry a credential"
        );
    }

    @Test
    void passesOverWhatDownloadsNoNamedFile() {
        Plugin download = plugin("io.github.download-maven-plugin");
        download.setConfiguration(configuration(Map.of(URL, DETECTION)));
        download.addExecution(wget(Map.of("outputFileName", "detection.onnx")));
        download.addExecution(wget(Map.of(URL, "https://models.example/v1/")));
        download.addExecution(wget(Map.of(URL, " ")));
        PluginExecution unconfigured = new PluginExecution();
        unconfigured.addGoal("wget");
        download.addExecution(unconfigured);
        PluginExecution artifact = new PluginExecution();
        artifact.addGoal("artifact");
        artifact.setConfiguration(configuration(Map.of(URL, DETECTION)));
        download.addExecution(artifact);
        Plugin other = plugin("org.codehaus.mojo");
        other.addExecution(wget(Map.of(URL, DETECTION)));
        assertEquals(List.of(), DownloadExecutions.of(module(download, other)));
    }

    private static MavenProject module(Plugin... plugins) {
        Build build = new Build();
        List.of(plugins).forEach(build::addPlugin);
        Model model = new Model();
        model.setBuild(build);
        MavenProject module = new MavenProject(model);
        module.setFile(new File(MODULE.toFile(), "pom.xml"));
        return module;
    }

    private static Plugin plugin(String group) {
        Plugin plugin = new Plugin();
        plugin.setGroupId(group);
        plugin.setArtifactId("download-maven-plugin");
        return plugin;
    }

    private static PluginExecution wget(Map<String, String> values) {
        PluginExecution execution = new PluginExecution();
        execution.addGoal("wget");
        execution.setConfiguration(configuration(values));
        return execution;
    }

    private static Xpp3Dom configuration(Map<String, String> values) {
        Xpp3Dom configuration = new Xpp3Dom("configuration");
        values.forEach(
            (name, text) -> {
                Xpp3Dom child = new Xpp3Dom(name);
                child.setValue(text);
                configuration.addChild(child);
            }
        );
        return configuration;
    }
}
