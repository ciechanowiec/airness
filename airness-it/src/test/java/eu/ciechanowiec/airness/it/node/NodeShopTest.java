package eu.ciechanowiec.airness.it.node;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.ConsumerSteps;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.NodeProjectSteps;
import eu.ciechanowiec.airness.it.NpmRegistry;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("node")
@ResourceLock("node")
class NodeShopTest {

    private static final String FRONTEND = "src/main/frontend";
    private static final String BUILT_ON = "built on Node v" + NodeProjectSteps.pinnedPattern("node");

    @Test
    void aJavaModuleWithAnInModuleFrontendPasses() {
        assertEquals(0, Run.SHOP.status(), Run.SHOP::toString);
    }

    @Test
    void theGatesRunTheNodeAndPnpmOfTheToolchain() {
        assertTrue(
            Run.SHOP.matches(
                "Node " + NodeProjectSteps.pinnedPattern("node") + " and pnpm " + NodeProjectSteps.pinnedPattern("pnpm")
                    + " of the toolchain, at /"
            ),
            Run.SHOP::toString
        );
    }

    @Test
    void theFrontendDependenciesAreInstalledFromItsLockfileRunningNoScript() {
        assertTrue(
            Run.SHOP.matches(
                "Running pnpm install --frozen-lockfile --ignore-scripts --ignore-pnpmfile in .*/src/main/frontend"
            ),
            Run.SHOP::toString
        );
    }

    @Test
    void onlyTheBuildScriptsAllowBuildsApprovesRunAfterTheInstall() {
        assertTrue(
            Run.SHOP.matches(
                "Running pnpm rebuild --ignore-pnpmfile --config[.]strict-dep-builds=false"
                    + " --config[.]dangerously-allow-all-builds=false in"
            ),
            Run.SHOP::toString
        );
    }

    @Test
    void aBuildScriptAllowBuildsApprovesRuns() {
        assertTrue(Run.APPROVED, "the postinstall marker of fixture-approved is missing from the virtual store");
    }

    @Test
    void aBuildScriptAllowBuildsRefusesDoesNotRun() {
        assertFalse(Run.DENIED, "the postinstall marker of fixture-denied is present in the virtual store");
    }

    @Test
    void anApprovedBuildOfAWorkspaceMemberAloneRunsToo() {
        assertTrue(Run.MEMBER, "the postinstall marker of fixture-member is missing from the virtual store");
    }

    @Test
    void theProjectLifecycleScriptsNeverRun() {
        assertFalse(Run.LIFECYCLE, "a root postinstall or prepare marker exists");
    }

    @Test
    void theGatesRunInTheDeclaredProjectOnTheHarnessNode() {
        assertTrue(Run.SHOP.matches("Node gate tests in src/main/frontend passed"), Run.SHOP::toString);
    }

    @Test
    void nodeRunBuildsTheFrontendIntoTheArtifactOnTheHarnessNode() {
        assertTrue(ConsumerSteps.anyLineMatches(Run.INDEX, BUILT_ON), Run.INDEX::toString);
    }

    @Test
    void skipModeStillBuildsTheFrontendOfAModuleThatRunsNodeRun() {
        assertEquals(0, Run.SKIP.status(), Run.SKIP::toString);
    }

    @Test
    void skipModePacksTheFrontendNodeRunBuiltIntoTheJar() {
        assertTrue(ConsumerSteps.anyLineMatches(Run.PACKED_INDEX, BUILT_ON), Run.PACKED_INDEX::toString);
    }

    @Test
    void skipModeRunsNoNodeGateThatJudges() {
        assertFalse(Run.SKIP.matches("Node gate (?!npm-inventory )"), Run.SKIP::toString);
    }

    @Test
    void skipModeStillWritesWhichNpmPackagesTheModuleShips() {
        assertTrue(Run.SKIP.matches("Node gate npm-inventory in [^ ]+ passed"), Run.SKIP::toString);
    }

    /**
     * The Java module whose frontend node-run builds into its artifact, its full build and its build in Skip mode, run
     * once, when the first test reaches them, with what each build left in the module read right after it.
     */
    private static final class Run {

        private static final String BUILD = """
            \n
                <build>
                    <plugins>
                        <plugin>
                            <groupId>eu.ciechanowiec</groupId>
                            <artifactId>airness-maven-plugin</artifactId>
                            <executions>
                                <execution>
                                    <id>frontend-build</id>
                                    <phase>generate-resources</phase>
                                    <goals>
                                        <goal>node-run</goal>
                                    </goals>
                                    <configuration>
                                        <project>src/main/frontend</project>
                                        <script>build</script>
                                    </configuration>
                                </execution>
                            </executions>
                        </plugin>
                    </plugins>
                </build>\
            """;

        private static final Consumer CONSUMER = shop();
        private static final Execution SHOP = CONSUMER.maven("node_shop", "airness:assets-sync", "clean", "verify");
        private static final Path STORE = CONSUMER.directory().resolve(FRONTEND + "/node_modules/.pnpm");
        private static final boolean APPROVED = NodeProjectSteps.postinstallRan(STORE, "fixture-approved");
        private static final boolean DENIED = NodeProjectSteps.postinstallRan(STORE, "fixture-denied");
        private static final boolean MEMBER = NodeProjectSteps.postinstallRan(STORE, "fixture-member");
        private static final Path PROJECT = CONSUMER.directory().resolve(FRONTEND);
        private static final boolean LIFECYCLE = Files.exists(PROJECT.resolve("root-postinstall-ran"))
            || Files.exists(PROJECT.resolve("root-prepare-ran"));
        private static final Optional<String> INDEX = CONSUMER.read("target/classes/static/index.html");
        private static final Execution SKIP = CONSUMER.maven("node_shop_skip", "clean", "package", "-DskipTests");
        private static final Optional<String> PACKED_INDEX = entry(
            CONSUMER.directory().resolve("target/consumer-9.4.2.jar")
        );

        @SneakyThrows
        private static Consumer shop() {
            Consumer shop = NodeProjectSteps.copyNodeFixture(Consumer.copy("node-shop"), FRONTEND);
            NpmRegistry.shared().install(NodeProjectSteps.project(shop, FRONTEND));
            return NodeProjectSteps.declareNodeProjects(shop, FRONTEND, BUILD);
        }

        // What unzip -p prints of the packed index page, nothing when the archive or the page is missing.
        @SneakyThrows
        private static Optional<String> entry(Path archive) {
            if (!Files.isRegularFile(archive)) {
                return Optional.empty();
            }
            try (ZipFile zip = new ZipFile(archive.toFile())) {
                return Optional.ofNullable(zip.getEntry("static/index.html")).map(found -> read(zip, found));
            }
        }

        @SneakyThrows
        private static String read(ZipFile zip, ZipEntry entry) {
            try (InputStream stream = zip.getInputStream(entry)) {
                return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            }
        }
    }
}
