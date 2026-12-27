package eu.ciechanowiec.airness.maven.shipped;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.maven.report.evidence.ModuleArtifacts;
import java.nio.file.Path;
import java.util.List;
import org.apache.maven.model.Plugin;
import org.apache.maven.model.PluginExecution;
import org.codehaus.plexus.util.xml.Xpp3Dom;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The Spring Boot plugin adds its loader and its tools to an archive it repackages, and no dependency names either.
 */
class BootLauncherTest {

    private static final String LOADER = "org.springframework.boot:spring-boot-loader:jar:4.2.1";
    private static final String TOOLS = "org.springframework.boot:spring-boot-jarmode-tools:jar:4.2.1";

    @TempDir
    private Path directory;

    @Test
    void namesTheLoaderAndTheToolsOfARepackagedArchive() {
        assertEquals(List.of(LOADER, TOOLS), this.added("repackage", "", ""));
        assertEquals(List.of(LOADER, TOOLS), this.added("repackage", "includeTools", "true"));
        assertEquals(List.of(LOADER, TOOLS), this.added("repackage", "layout", "JAR"));
    }

    @Test
    void leavesTheToolsOutWhereTheyAreTurnedOff() {
        assertEquals(List.of(LOADER), this.added("repackage", "includeTools", " false "));
    }

    @Test
    void readsAPluginWhoseGoalIsNamedOnTheCommandLine() {
        assertEquals(List.of(LOADER, TOOLS), this.identities(boot()));
    }

    @Test
    void addsNothingWhereNoExecutionRepackages() {
        assertEquals(List.of(), this.added("build-info", "", ""));
        assertEquals(
            List.of(), BootLauncher.artifacts(ShippedFixtures.project(this.directory, new Plugin())),
            "another plugin adds nothing"
        );
    }

    private List<String> added(String goal, String parameter, String value) {
        PluginExecution execution = new PluginExecution();
        execution.addGoal(goal);
        if (!parameter.isEmpty()) {
            Xpp3Dom configured = new Xpp3Dom(parameter);
            configured.setValue(value);
            Xpp3Dom configuration = new Xpp3Dom("configuration");
            configuration.addChild(configured);
            execution.setConfiguration(configuration);
        }
        Plugin plugin = boot();
        plugin.addExecution(execution);
        return this.identities(plugin);
    }

    private List<String> identities(Plugin plugin) {
        return BootLauncher.artifacts(ShippedFixtures.project(this.directory, plugin)).stream()
            .map(ModuleArtifacts::identity).toList();
    }

    private static Plugin boot() {
        Plugin plugin = new Plugin();
        plugin.setGroupId("org.springframework.boot");
        plugin.setArtifactId("spring-boot-maven-plugin");
        plugin.setVersion("4.2.1");
        return plugin;
    }
}
