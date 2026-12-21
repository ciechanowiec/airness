package eu.ciechanowiec.airness.it.node;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.NodeProjectSteps;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("node")
@ResourceLock("node")
class NodeUndeclaredTest {

    @Test
    void anUndeclaredPackageJsonFailsTheModule() {
        assertEquals(1, Run.UNDECLARED.status(), Run.UNDECLARED::toString);
    }

    @Test
    void theFailureNamesTheFrontendAndThePropertyToFix() {
        assertTrue(
            Run.UNDECLARED.matches(
                "ui/package[.]json is a node project that no gate checks; add it to airness[.]node[.]projects"
            ),
            Run.UNDECLARED::toString
        );
    }

    @Test
    void aDeclaredFolderWithoutAPackageJsonFails() {
        assertTrue(
            Run.UNDECLARED.matches("missing has no package[.]json; fix airness[.]node[.]projects"),
            Run.UNDECLARED::toString
        );
    }

    @Test
    void aProjectMayNotChooseAPnpmOfItsOwn() {
        assertTrue(
            Run.UNDECLARED.matches("web/package[.]json: packageManager lets pnpm choose a pnpm or Node of its own"),
            Run.UNDECLARED::toString
        );
    }

    @Test
    void aPackageJsonRepeatsTheLicenseOfTheRootPom() {
        assertTrue(
            Run.UNDECLARED.matches(
                "ui/package[.]json declares license MIT, but the root pom names LicenseRef-Proprietary"
            ),
            Run.UNDECLARED::toString
        );
    }

    @Test
    void aProprietaryPackageJsonIsKeptOffTheRegistry() {
        assertTrue(
            Run.UNDECLARED.matches("web/package[.]json declares the code proprietary but is not \"private\": true"),
            Run.UNDECLARED::toString
        );
    }

    @Test
    void aDependencyNamesItsExactVersion() {
        assertTrue(
            Run.UNDECLARED.matches(
                "ui/package[.]json: dependencies left-pad asks for \\^1[.]3[.]0; name the exact version"
            ),
            Run.UNDECLARED::toString
        );
    }

    @Test
    void pnpmLockYamlIsTheOnlyLockfile() {
        assertTrue(
            Run.UNDECLARED.matches("web/package-lock[.]json is a lockfile pnpm never reads; remove it"),
            Run.UNDECLARED::toString
        );
    }

    @Test
    void aRegistryIsReachedWithItsCertificateChecked() {
        assertTrue(
            Run.UNDECLARED.matches("web/[.]npmrc: strict-ssl false turns the registry's certificate check off"),
            Run.UNDECLARED::toString
        );
    }

    /**
     * The Java module that gains a package.json in a folder nobody declared, batched with every other node-projects
     * defect, and its validate run, run once, when the first test reaches them.
     */
    private static final class Run {

        private static final String UNDECLARED_MANIFEST = """
            {
              "private": true,
              "license": "MIT",
              "dependencies": {
                "left-pad": "^1.3.0"
              }
            }
            """;

        private static final String OWN_PNPM_MANIFEST = """
            {
              "license": "LicenseRef-Proprietary",
              "packageManager": "pnpm@11.0.0"
            }
            """;

        private static final String LOCKFILE = """
            {}
            """;

        private static final String NPMRC = """
            strict-ssl=false
            """;

        private static final Consumer CONSUMER = NodeProjectSteps.declareNodeProjects(
            Consumer.copy("node-undeclared").write("ui/package.json", UNDECLARED_MANIFEST)
                .write("web/package-lock.json", LOCKFILE).write("web/.npmrc", NPMRC)
                .write("web/package.json", OWN_PNPM_MANIFEST),
            "web,missing", ""
        );
        private static final Execution UNDECLARED = CONSUMER.maven(
            "node_undeclared", "airness:assets-sync", "validate"
        );
    }
}
