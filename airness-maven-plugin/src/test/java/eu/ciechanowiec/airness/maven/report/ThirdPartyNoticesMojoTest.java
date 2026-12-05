package eu.ciechanowiec.airness.maven.report;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.apache.maven.model.Build;
import org.apache.maven.model.Model;
import org.apache.maven.model.Plugin;
import org.apache.maven.model.PluginExecution;
import org.apache.maven.project.MavenProject;
import org.junit.jupiter.api.Test;

/**
 * The notices enter the compiled output only of a module whose archive embeds its dependencies, so a library's
 * archive never carries a claim about components it does not hold.
 */
class ThirdPartyNoticesMojoTest {

    private static final String MAVEN = "org.apache.maven.plugins";
    private static final String JAR = "jar";
    private static final String BOOT = "org.springframework.boot";
    private static final String BOOT_PLUGIN = "spring-boot-maven-plugin";

    @Test
    void placesTheNoticesInAWebArchiveAndAModuleThatShadesAssemblesOrRepackages() {
        assertTrue(ThirdPartyNoticesMojo.repackages(module("war", "", "", "")));
        assertTrue(ThirdPartyNoticesMojo.repackages(module(JAR, MAVEN, "maven-shade-plugin", "shade")));
        assertTrue(ThirdPartyNoticesMojo.repackages(module(JAR, MAVEN, "maven-assembly-plugin", "single")));
        assertTrue(
            ThirdPartyNoticesMojo.repackages(
                module(JAR, BOOT, BOOT_PLUGIN, "repackage")
            )
        );
    }

    @Test
    void placesTheNoticesWhereTheRepackagingGoalIsNamedOnTheCommandLine() {
        assertTrue(ThirdPartyNoticesMojo.repackages(module(JAR, BOOT, BOOT_PLUGIN, "")));
    }

    @Test
    void leavesALibraryAlone() {
        assertFalse(ThirdPartyNoticesMojo.repackages(module(JAR, "", "", "")));
        assertFalse(ThirdPartyNoticesMojo.repackages(module(JAR, MAVEN, "maven-jar-plugin", JAR)));
    }

    private static MavenProject module(String packaging, String group, String artifact, String goal) {
        Model model = new Model();
        model.setPackaging(packaging);
        Build build = new Build();
        if (!group.isEmpty()) {
            build.addPlugin(plugin(group, artifact, goal));
        }
        model.setBuild(build);
        return new MavenProject(model);
    }

    // A plugin with no goal is one the module declares and whose goal is named on the command line.
    private static Plugin plugin(String group, String artifact, String goal) {
        Plugin plugin = new Plugin();
        plugin.setGroupId(group);
        plugin.setArtifactId(artifact);
        if (!goal.isEmpty()) {
            PluginExecution execution = new PluginExecution();
            execution.addGoal(goal);
            plugin.addExecution(execution);
        }
        return plugin;
    }
}
