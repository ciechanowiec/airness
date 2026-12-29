package eu.ciechanowiec.airness.it.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.ConsumerSteps;
import eu.ciechanowiec.airness.it.ConsumerTemplate;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.PomEdits;
import java.nio.file.Files;
import java.util.Optional;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

// Managed files follow layers rather than the parent chain. One monorepo proves both wiring facts: its root inherits
// only the generic parent yet carries the Java and node blocks, and the Java module's embedded frontend receives the
// node block although that module never names a node parent. The selection rules themselves are unit-tested in
// airness-governance, and these runs prove the installed goals read the whole repository's models, from the root and
// from inside one member.
@Tag("repository")
@ResourceLock("repository")
class ManagedFilesTest {

    private static final String POM = "pom.xml";
    private static final String IGNORE = ".gitignore";
    private static final String INSTRUCTIONS = "AGENTS.md";
    private static final String FRONTEND_INSTRUCTIONS = "shop/src/main/frontend/AGENTS.md";
    private static final String TOOLS = ".tool-versions";
    private static final String NODE_VERSION = ".nvmrc";
    private static final String SETTINGS = ".claude/settings.json";
    private static final String STALE_SETTINGS = """
        {"permissions": {"deny": ["Edit(rewrite.yml)", "Edit(/.editorconfig)", "Edit(notes.txt)"]}}
        """;
    private static final String NODE_BLOCK = "^<!-- BEGIN AIRNESS MANAGED: node -->$";

    private static final String ROOT_POM = """
        <?xml version="1.0" encoding="UTF-8"?>
        <project xmlns="http://maven.apache.org/POM/4.0.0">
            <modelVersion>4.0.0</modelVersion>

            <parent>
                <groupId>eu.ciechanowiec</groupId>
                <artifactId>airness-parent</artifactId>
                <version>@AIRNESS_VERSION@</version>
                <relativePath/>
            </parent>

            <groupId>org.sample</groupId>
            <artifactId>platform</artifactId>
            <version>9.4.2</version>
            <packaging>pom</packaging>

            <modules>
                <module>shop</module>
                <module>web</module>
            </modules>

            <properties>
                <airness.package.root>org.sample</airness.package.root>
            </properties>
        </project>
        """;

    private static final String SHOP_POM = """
        <?xml version="1.0" encoding="UTF-8"?>
        <project xmlns="http://maven.apache.org/POM/4.0.0">
            <modelVersion>4.0.0</modelVersion>

            <parent>
                <groupId>eu.ciechanowiec</groupId>
                <artifactId>airness-parent-java</artifactId>
                <version>@AIRNESS_VERSION@</version>
                <relativePath/>
            </parent>

            <groupId>org.sample</groupId>
            <artifactId>shop</artifactId>
            <version>9.4.2</version>

            <properties>
                <airness.node.projects>src/main/frontend</airness.node.projects>
                <airness.package.root>org.sample</airness.package.root>
            </properties>
        </project>
        """;

    private static final String WEB_POM = """
        <?xml version="1.0" encoding="UTF-8"?>
        <project xmlns="http://maven.apache.org/POM/4.0.0">
            <modelVersion>4.0.0</modelVersion>

            <parent>
                <groupId>eu.ciechanowiec</groupId>
                <artifactId>airness-parent</artifactId>
                <version>@AIRNESS_VERSION@</version>
                <relativePath/>
            </parent>

            <groupId>org.sample</groupId>
            <artifactId>web</artifactId>
            <version>9.4.2</version>
            <packaging>pom</packaging>

            <properties>
                <airness.node.projects>.</airness.node.projects>
                <airness.package.root>org.sample</airness.package.root>
            </properties>
        </project>
        """;

    private static final String PACKAGE = """
        {
          "private": true,
          "license": "LicenseRef-Proprietary"
        }
        """;

    private static final String PLATFORM_INSTRUCTIONS = """
        # Platform instructions

        Run the Maven verification before committing a change.
        """;

    private static final String DRIFTED_INSTRUCTIONS = """
        # Frontend instructions
        """;

    @Test
    void aSyncedMonorepoRootPassesItsAssetCheck() {
        assertEquals(0, Run.ROOT.status(), Run.ROOT::toString);
    }

    @Test
    void theGenericRootCarriesTheGenericGitignoreBlock() {
        assertTrue(Run.PLATFORM.fileMatches(IGNORE, "^# BEGIN AIRNESS MANAGED: generic$"), ".gitignore did not match");
    }

    @Test
    void theRootAgentsMdCarriesTheGenericBlock() {
        assertTrue(
            Run.PLATFORM.fileMatches(INSTRUCTIONS, "^<!-- BEGIN AIRNESS MANAGED: generic -->$"),
            "AGENTS.md did not match"
        );
    }

    @Test
    void theGenericRootCarriesTheJavaGitignoreBlock() {
        assertTrue(Run.PLATFORM.fileMatches(IGNORE, "^# BEGIN AIRNESS MANAGED: java$"), ".gitignore did not match");
    }

    @Test
    void theRootAgentsMdCarriesTheJavaBlock() {
        assertTrue(
            Run.PLATFORM.fileMatches(INSTRUCTIONS, "^<!-- BEGIN AIRNESS MANAGED: java -->$"), "AGENTS.md did not match"
        );
    }

    @Test
    void theGenericRootCarriesTheNodeGitignoreBlock() {
        assertTrue(Run.PLATFORM.fileMatches(IGNORE, "^# BEGIN AIRNESS MANAGED: node$"), ".gitignore did not match");
    }

    @Test
    void theRootAgentsMdCarriesTheNodeBlock() {
        assertTrue(Run.PLATFORM.fileMatches(INSTRUCTIONS, NODE_BLOCK), "AGENTS.md did not match");
    }

    @Test
    void theFrontendEmbeddedInAJavaModuleReceivesTheNodeBlock() {
        assertTrue(
            ConsumerSteps.anyLineMatches(Run.SYNCED_FRONTEND, NODE_BLOCK), "the frontend AGENTS.md did not match"
        );
    }

    @Test
    void theEmbeddedFrontendCarriesNoRootBlock() {
        assertTrue(
            Run.SYNCED_FRONTEND.isPresent()
                && !ConsumerSteps.anyLineMatches(Run.SYNCED_FRONTEND, "MANAGED: (generic|java)"),
            "the frontend AGENTS.md is missing or carries a root block"
        );
    }

    @Test
    void aNodeModuleReceivesTheNodeBlock() {
        assertTrue(Run.PLATFORM.fileMatches("web/AGENTS.md", NODE_BLOCK), "web/AGENTS.md did not match");
    }

    @Test
    void theRootNamesTheToolsOfEveryStackInTheRepository() {
        assertTrue(
            Run.PLATFORM.fileMatches(TOOLS, "^maven [0-9.]+$") && Run.PLATFORM.fileMatches(TOOLS, "^nodejs [0-9.]+$")
                && Run.PLATFORM.fileMatches(TOOLS, "^opentofu [0-9.]+$"),
            ".tool-versions lacks a tool"
        );
    }

    @Test
    void theRootVersionFilesHoldAnExactRelease() {
        String exact = "^[0-9]+[.][0-9]+[.][0-9]+$";
        assertTrue(
            Run.PLATFORM.fileMatches(".opentofu-version", exact) && Run.SYNCED_NODE.filter(
                version -> version.strip().matches(exact)
            ).isPresent(),
            "a version file holds no exact release"
        );
    }

    @Test
    void theEditDenialsOfOwnedAndForbiddenFilesAreRemoved() {
        assertTrue(
            Run.SYNCED_SETTINGS.filter(
                settings -> !settings.contains("rewrite.yml") && !settings.contains(".editorconfig")
                    && settings.contains("Edit(notes.txt)")
            ).isPresent(), Run.SYNCED_SETTINGS::toString
        );
    }

    @Test
    void aDriftedVersionFileIsReported() {
        assertTrue(Run.MEMBER.matches("[.]nvmrc [(]run mvn airness:assets-sync to restore it"), Run.MEMBER::toString);
    }

    @Test
    void aSecondVersionFileIsReported() {
        assertTrue(
            Run.MEMBER.matches("web/[.]node-version [(]fnm reads the [.]nvmrc Airness writes"), Run.MEMBER::toString
        );
    }

    @Test
    void aPinnedToolListedAgainIsReported() {
        assertTrue(
            Run.MEMBER.matches("[.]tool-versions:[0-9]+ nodejs [(]the Airness toolchain decides its version"),
            Run.MEMBER::toString
        );
    }

    @Test
    void aJavaModuleReliesOnTheRootJavaBlock() {
        assertFalse(Run.SHOP_INSTRUCTIONS_WRITTEN, "shop/AGENTS.md was written");
    }

    @Test
    void aMemberOnlyRunReportsWithoutStopping() {
        assertEquals(0, Run.MEMBER.status(), Run.MEMBER::toString);
    }

    @Test
    void aMemberOnlyRunStillReadsTheEmbeddedFrontend() {
        assertTrue(
            Run.MEMBER.matches(
                "shop/src/main/frontend/AGENTS[.]md [(]run mvn airness:assets-sync to restore its managed blocks"
            ),
            Run.MEMBER::toString
        );
    }

    @Test
    void aMemberOnlyRunAcceptsEveryBlockTheRootNeeds() {
        assertEquals(1, Run.MEMBER.count("to restore its managed blocks"), Run.MEMBER::toString);
    }

    /**
     * The builds every test reads, with the frontend instructions as the root build left them, run once and in this
     * order when the first test reaches them.
     */
    private static final class Run {

        private static final Consumer PLATFORM = Consumer.empty("managed-platform")
            .copyFrom(ConsumerTemplate.directory().resolve(".mvn"), ".mvn").write(POM, ROOT_POM)
            .edit(POM, pom -> PomEdits.ownMetadata(pom, "platform")).write("shop/pom.xml", SHOP_POM)
            .edit("shop/pom.xml", pom -> PomEdits.ownMetadata(pom, "shop")).write("web/pom.xml", WEB_POM)
            .edit("web/pom.xml", pom -> PomEdits.ownMetadata(pom, "web"))
            .write("shop/src/main/frontend/package.json", PACKAGE).write("web/package.json", PACKAGE)
            .write("infra/main.tf", "output \"ready\" {\n  value = true\n}\n")
            .write(SETTINGS, STALE_SETTINGS).write(INSTRUCTIONS, PLATFORM_INSTRUCTIONS).initialize().commit(
                "test(it): create a monorepo fixture",
                "The fixture proves that managed files follow the layers of every module."
            );
        private static final Execution ROOT = PLATFORM.maven("managed_root", "airness:assets-sync", "validate");
        private static final Optional<String> SYNCED_SETTINGS = PLATFORM.read(SETTINGS);
        private static final Optional<String> SYNCED_FRONTEND = PLATFORM.read(FRONTEND_INSTRUCTIONS);
        private static final Optional<String> SYNCED_NODE = PLATFORM.read(NODE_VERSION);
        private static final boolean SHOP_INSTRUCTIONS_WRITTEN = Files.exists(
            PLATFORM.directory().resolve("shop/AGENTS.md")
        );
        private static final Execution MEMBER = member();

        // Inside one member the reactor holds neither the Java module nor the frontend. The planted drift in the
        // frontend must still be reported, and the root's Java block must not be called unexpected.
        private static Execution member() {
            PLATFORM.write(FRONTEND_INSTRUCTIONS, DRIFTED_INSTRUCTIONS).write(NODE_VERSION, "26\n")
                .write("web/.node-version", "26\n").edit(TOOLS, tools -> tools + "\nnodejs 24.0.0\n");
            return Consumer.empty("managed-platform/web")
                .maven("managed_member", "validate", "-Dairness.enforce=false");
        }
    }
}
