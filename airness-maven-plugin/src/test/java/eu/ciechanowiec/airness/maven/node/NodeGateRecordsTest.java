package eu.ciechanowiec.airness.maven.node;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.apache.maven.model.Plugin;
import org.apache.maven.model.PluginExecution;
import org.junit.jupiter.api.Test;

/**
 * A build that skips the checks still writes which npm packages a module ships, where it installs them.
 */
class NodeGateRecordsTest {

    private static final String INVENTORY = "npm-inventory";

    @Test
    void writesTheInventoryOfAModuleThatBuildsItsFrontendInEveryBuild() {
        assertTrue(NodeGateMojo.records(INVENTORY, List.of(binding("node-run"))));
    }

    @Test
    void skipsEveryJudgingGateAndTheInventoryOfAModuleThatInstallsNothing() {
        assertFalse(NodeGateMojo.records("eslint", List.of(binding("node-run"))));
        assertFalse(NodeGateMojo.records(INVENTORY, List.of(binding("node-gate"))));
        assertFalse(NodeGateMojo.records(null, List.of(binding("node-run"))));
    }

    private static Plugin binding(String goal) {
        PluginExecution execution = new PluginExecution();
        execution.addGoal(goal);
        Plugin plugin = new Plugin();
        plugin.setGroupId("eu.ciechanowiec");
        plugin.setArtifactId("airness-maven-plugin");
        plugin.addExecution(execution);
        return plugin;
    }
}
