package eu.ciechanowiec.airness.maven.java;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.apache.maven.model.Build;
import org.apache.maven.model.Model;
import org.apache.maven.model.Plugin;
import org.apache.maven.model.PluginExecution;
import org.apache.maven.project.MavenProject;
import org.codehaus.plexus.util.xml.Xpp3Dom;
import org.junit.jupiter.api.Test;

/**
 * The relocation patterns of a module's shade plugin, at the plugin and in each execution, as package prefixes.
 */
class ShadeRelocationsTest {

    @Test
    void readsThePatternsOfThePluginAndOfEachExecutionAsSlashSeparatedPrefixes() {
        Plugin shade = new Plugin();
        shade.setGroupId("org.apache.maven.plugins");
        shade.setArtifactId("maven-shade-plugin");
        shade.setConfiguration(relocating("edu.umd.cs.findbugs"));
        PluginExecution execution = new PluginExecution();
        execution.setConfiguration(relocating("org/jfree/"));
        shade.addExecution(execution);
        PluginExecution unconfigured = new PluginExecution();
        shade.addExecution(unconfigured);
        PluginExecution blank = new PluginExecution();
        blank.setConfiguration(relocating(" "));
        shade.addExecution(blank);
        Plugin other = new Plugin();
        other.setGroupId("org.apache.maven.plugins");
        other.setArtifactId("maven-jar-plugin");
        other.setConfiguration(relocating("com.unrelated"));
        Model model = new Model();
        Build build = new Build();
        build.addPlugin(shade);
        build.addPlugin(other);
        model.setBuild(build);
        assertEquals(List.of("edu/umd/cs/findbugs/", "org/jfree/"), ShadeRelocations.of(new MavenProject(model)));
    }

    private static Xpp3Dom relocating(String pattern) {
        Xpp3Dom value = new Xpp3Dom("pattern");
        value.setValue(pattern);
        Xpp3Dom relocation = new Xpp3Dom("relocation");
        relocation.addChild(value);
        Xpp3Dom relocations = new Xpp3Dom("relocations");
        relocations.addChild(relocation);
        Xpp3Dom configuration = new Xpp3Dom("configuration");
        configuration.addChild(relocations);
        return configuration;
    }
}
