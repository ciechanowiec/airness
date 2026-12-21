package eu.ciechanowiec.airness.it.node;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.ConsumerSteps;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.NodeProjectSteps;
import eu.ciechanowiec.airness.it.NpmRegistry;
import java.util.List;
import java.util.Optional;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("node")
@ResourceLock("node")
class NodePortalTest {

    private static final String RESULT = "\"gate\": \"tests\"";

    @Test
    void twoFrontendsInCustomFoldersPass() {
        assertEquals(0, Run.PORTAL.status(), Run.PORTAL::toString);
    }

    @Test
    void theGatesRunInSourceMainWebappAdmin() {
        assertTrue(Run.PORTAL.matches("Node gate tests in src/main/webapp/admin passed"), Run.PORTAL::toString);
    }

    @Test
    void theResultForSourceMainWebappAdminLiesUnderItsOwnKey() {
        assertTrue(ConsumerSteps.anyLineMatches(Run.ADMIN_RESULT, RESULT), Run.ADMIN_RESULT::toString);
    }

    @Test
    void theGatesRunInUiStorefront() {
        assertTrue(Run.PORTAL.matches("Node gate tests in ui/storefront passed"), Run.PORTAL::toString);
    }

    @Test
    void theResultForUiStorefrontLiesUnderItsOwnKey() {
        assertTrue(ConsumerSteps.anyLineMatches(Run.STOREFRONT_RESULT, RESULT), Run.STOREFRONT_RESULT::toString);
    }

    @Test
    void aProjectNamingAPnpmOfItsOwnStillInstallsWithThePinnedPnpm() {
        assertTrue(
            ConsumerSteps.anyLineMatches(Run.INSTALL_LOG, "using pnpm v" + NodeProjectSteps.pinned("pnpm")),
            Run.INSTALL_LOG::toString
        );
    }

    @Test
    void aFailingGateNamesTheFrontendItFailedIn() {
        assertTrue(Run.FAILING.matches("Node gate types in ui/storefront failed"), Run.FAILING::toString);
    }

    @Test
    void theOtherFrontendStillPassesTheSameGate() {
        assertTrue(Run.FAILING.matches("Node gate types in src/main/webapp/admin passed"), Run.FAILING::toString);
    }

    @Test
    void nodeGateFromTheCommandLineIsRefused() {
        assertTrue(
            Run.FAILING.matches("airness:node-gate runs only in the node-gate executions the Airness parents bind"),
            Run.FAILING::toString
        );
    }

    /**
     * The consumer with two frontends in custom folders, its passing build, and its report-only build once one
     * frontend gained a type error and a pnpm of its own, run once, when the first test reaches them.
     */
    private static final class Run {

        private static final String ADMIN = "src/main/webapp/admin";
        private static final String STOREFRONT = "ui/storefront";
        private static final String WRONG = """
            export const wrong: number = 'text'
            """;

        // The packageManager field, which node-projects reports and the install that follows ignores.
        private static final String PACKAGE_MANAGER = """
            import json
            import sys

            path = sys.argv[1]
            with open(path, encoding='utf-8') as manifest:
                document = json.load(manifest)
            document['packageManager'] = 'pnpm@10.0.0'
            with open(path, 'w', encoding='utf-8') as manifest:
                json.dump(document, manifest, indent=2)
                manifest.write('\\n')
            """;

        private static final Consumer CONSUMER = portal();
        private static final Execution PORTAL = CONSUMER.maven("node_portal", "airness:assets-sync", "clean", "verify");
        private static final Optional<String> ADMIN_RESULT = CONSUMER.read(
            "target/airness/node/projects/" + ADMIN + "/tests.json"
        );
        private static final Optional<String> STOREFRONT_RESULT = CONSUMER.read(
            "target/airness/node/projects/" + STOREFRONT + "/tests.json"
        );
        // Report-only, so the same run also reaches the command-line node-gate, named before verify.
        private static final Execution FAILING = NodeProjectSteps.python(
            CONSUMER.write(STOREFRONT + "/src/wrong.ts", WRONG), "node_portal_package_manager",
            List.of("-c", PACKAGE_MANAGER, CONSUMER.directory().resolve(STOREFRONT + "/package.json").toString())
        ).maven("node_failing", "airness:node-gate", "verify", "-Dairness.enforce=false");
        private static final Optional<String> INSTALL_LOG = CONSUMER.read(
            "target/airness/node-logs/projects/" + STOREFRONT + "/install.log"
        );

        @SneakyThrows
        private static Consumer portal() {
            Consumer portal = Consumer.copy("node-portal");
            NodeProjectSteps.copyNodeFixture(portal, ADMIN);
            NodeProjectSteps.copyNodeFixture(portal, STOREFRONT);
            NpmRegistry.shared().install(NodeProjectSteps.project(portal, ADMIN));
            NpmRegistry.shared().install(NodeProjectSteps.project(portal, STOREFRONT));
            return NodeProjectSteps.declareNodeProjects(portal, ADMIN + "," + STOREFRONT, "");
        }
    }
}
