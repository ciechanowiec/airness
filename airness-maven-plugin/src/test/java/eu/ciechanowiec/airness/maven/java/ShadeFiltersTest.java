package eu.ciechanowiec.airness.maven.java;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.apache.maven.model.Build;
import org.apache.maven.model.Model;
import org.apache.maven.model.Plugin;
import org.apache.maven.model.PluginExecution;
import org.apache.maven.project.MavenProject;
import org.codehaus.plexus.util.xml.Xpp3Dom;
import org.junit.jupiter.api.Test;

/**
 * The excludes of the filters a module's shade configurations apply to every artifact, per configuration.
 */
class ShadeFiltersTest {

    @Test
    void readsTheExcludesOfEveryArtifactFiltersAtThePluginAndInEachExecution() {
        Plugin shade = plugin("maven-shade-plugin");
        shade.setConfiguration(configuration(filter("*:*", "LICENSE*", " NOTICE* ")));
        PluginExecution execution = new PluginExecution();
        execution.setId("repackage");
        execution.setConfiguration(
            configuration(filter("*:*", "README*"), filter("com.microsoft.onnxruntime:onnxruntime", "win/**"))
        );
        shade.addExecution(execution);
        PluginExecution unconfigured = new PluginExecution();
        unconfigured.setId("unconfigured");
        shade.addExecution(unconfigured);
        Plugin other = plugin("maven-jar-plugin");
        other.setConfiguration(configuration(filter("*:*", "unrelated")));
        assertEquals(
            Map.of("plugin configuration", List.of("LICENSE*", "NOTICE*"), "execution repackage", List.of("README*")),
            ShadeFilters.of(project(shade, other))
        );
    }

    /*
     * A configuration Maven did not read as XML says nothing, and an exclude without a pattern excludes nothing.
     */
    @Test
    void passesOverAConfigurationThatIsNoXmlAndAnExcludeWithoutAPattern() {
        Plugin shade = plugin("maven-shade-plugin");
        shade.setConfiguration("not a configuration");
        PluginExecution execution = new PluginExecution();
        execution.setId("repackage");
        Xpp3Dom configuration = configuration(filter("*:*", "LICENSE*"));
        configuration.getChild("filters").getChild("filter").getChild("excludes").addChild(new Xpp3Dom("exclude"));
        execution.setConfiguration(configuration);
        shade.addExecution(execution);
        assertEquals(Map.of("execution repackage", List.of("LICENSE*")), ShadeFilters.of(project(shade)));
    }

    @Test
    void readsNothingOfAModuleThatDoesNotShade() {
        assertEquals(Map.of(), ShadeFilters.of(project(plugin("maven-jar-plugin"))));
    }

    private static MavenProject project(Plugin... plugins) {
        Build build = new Build();
        for (Plugin plugin : plugins) {
            build.addPlugin(plugin);
        }
        Model model = new Model();
        model.setBuild(build);
        return new MavenProject(model);
    }

    private static Plugin plugin(String artifactId) {
        Plugin plugin = new Plugin();
        plugin.setGroupId("org.apache.maven.plugins");
        plugin.setArtifactId(artifactId);
        return plugin;
    }

    private static Xpp3Dom configuration(Xpp3Dom... filters) {
        Xpp3Dom list = new Xpp3Dom("filters");
        for (Xpp3Dom filter : filters) {
            list.addChild(filter);
        }
        Xpp3Dom configuration = new Xpp3Dom("configuration");
        configuration.addChild(list);
        return configuration;
    }

    private static Xpp3Dom filter(String artifact, String... patterns) {
        Xpp3Dom filter = new Xpp3Dom("filter");
        Xpp3Dom selected = new Xpp3Dom("artifact");
        selected.setValue(artifact);
        filter.addChild(selected);
        Xpp3Dom excludes = new Xpp3Dom("excludes");
        Stream.of(patterns).map(ShadeFiltersTest::exclude).forEach(excludes::addChild);
        filter.addChild(excludes);
        return filter;
    }

    private static Xpp3Dom exclude(String pattern) {
        Xpp3Dom exclude = new Xpp3Dom("exclude");
        exclude.setValue(pattern);
        return exclude;
    }
}
