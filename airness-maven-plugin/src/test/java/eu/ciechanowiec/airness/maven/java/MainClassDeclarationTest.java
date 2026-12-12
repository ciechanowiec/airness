package eu.ciechanowiec.airness.maven.java;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.stream.Stream;
import org.apache.maven.model.Build;
import org.apache.maven.model.Model;
import org.apache.maven.model.Plugin;
import org.apache.maven.model.PluginExecution;
import org.apache.maven.project.MavenProject;
import org.codehaus.plexus.util.xml.Xpp3Dom;
import org.junit.jupiter.api.Test;

/**
 * A module is an application when a packaging plugin names the main class of its archive.
 */
class MainClassDeclarationTest {

    private static final String SHADE = "maven-shade-plugin";
    private static final String MAIN = "org.sample.Main";

    @Test
    void readsTheMainClassOfTheShadeManifestTransformerInAnExecution() {
        Plugin shade = plugin(SHADE);
        PluginExecution execution = new PluginExecution();
        execution.setConfiguration(
            element("configuration", element("transformers", element("transformer", value("mainClass", MAIN))))
        );
        shade.addExecution(execution);
        assertTrue(MainClassDeclaration.declared(module(shade)));
    }

    @Test
    void readsTheMainClassEntryOfTheShadeManifestTransformer() {
        Plugin shade = plugin(SHADE);
        shade.setConfiguration(
            element(
                "configuration",
                element("transformers", element("transformer", element("manifestEntries", value("Main-Class", MAIN))))
            )
        );
        assertTrue(MainClassDeclaration.declared(module(shade)));
    }

    @Test
    void readsTheArchiveManifestOfTheJarAndAssemblyPlugins() {
        for (String packaging : new String[] {"maven-jar-plugin", "maven-assembly-plugin"}) {
            Plugin plugin = plugin(packaging);
            plugin.setConfiguration(
                element("configuration", element("archive", element("manifest", value("mainClass", MAIN))))
            );
            assertTrue(MainClassDeclaration.declared(module(plugin)), packaging);
        }
    }

    @Test
    void leavesALibraryWithoutAMainClassALibrary() {
        Plugin jar = plugin("maven-jar-plugin");
        jar.setConfiguration(
            element(
                "configuration",
                element("archive", element("manifest", value("addDefaultImplementationEntries", "true")))
            )
        );
        Plugin shade = plugin(SHADE);
        shade.setConfiguration(element("configuration", value("mainClass", " ")));
        Plugin other = plugin("exec-maven-plugin");
        other.setConfiguration(element("configuration", value("mainClass", MAIN)));
        assertFalse(MainClassDeclaration.declared(module(jar, shade, other)));
        assertFalse(MainClassDeclaration.declared(module()));
    }

    private static MavenProject module(Plugin... plugins) {
        Build build = new Build();
        Stream.of(plugins).forEach(build::addPlugin);
        Model model = new Model();
        model.setBuild(build);
        return new MavenProject(model);
    }

    private static Plugin plugin(String artifactId) {
        Plugin plugin = new Plugin();
        plugin.setGroupId(artifactId.startsWith("exec") ? "org.codehaus.mojo" : "org.apache.maven.plugins");
        plugin.setArtifactId(artifactId);
        return plugin;
    }

    private static Xpp3Dom element(String name, Xpp3Dom child) {
        Xpp3Dom element = new Xpp3Dom(name);
        element.addChild(child);
        return element;
    }

    private static Xpp3Dom value(String name, String text) {
        Xpp3Dom element = new Xpp3Dom(name);
        element.setValue(text);
        return element;
    }
}
