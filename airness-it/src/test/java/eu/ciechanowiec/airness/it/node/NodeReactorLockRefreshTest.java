package eu.ciechanowiec.airness.it.node;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.PomEdits;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

/**
 * A reactor of two node modules, each with a stale lockfile of its own, needs one build to refresh both and a second
 * one to go on, rather than one build per module.
 */
@Tag("node")
@ResourceLock("node")
class NodeReactorLockRefreshTest {

    @Test
    void ciRefusesAndRewritesNoLock() {
        assertNotEquals(0, Run.CI.status(), Run.CI::toString);
        assertTrue(Run.CI.matches("CI refreshes no lock"), Run.CI::toString);
        assertTrue(Run.CI_KEPT, "it rewrote a lock under CI=true");
    }

    @Test
    void aFormatRunLeavesBothLocks() {
        assertEquals(0, Run.FORMAT.status(), Run.FORMAT::toString);
        assertTrue(Run.FORMAT_KEPT, "it rewrote a lock in a format run");
    }

    @Test
    void oneBuildRefreshesBothLocksAndStopsOnce() {
        assertNotEquals(0, Run.STALE.status(), Run.STALE::toString);
        assertTrue(Run.STALE_REFRESHED, Run.STALE::toString);
        assertTrue(
            Run.STALE.matches(
                "Refreshed .*first/pnpm-lock[.]yaml, .*second/pnpm-lock[.]yaml, so this build stops here"
            ),
            Run.STALE::toString
        );
    }

    @Test
    void noRouteToTheRegistryOutlivesTheBuild() {
        assertTrue(
            Run.MODULES.stream().allMatch(module -> Run.REACTOR.read(module + "/.npmrc").isEmpty()),
            "a module keeps a line that leads to a registry that no longer runs"
        );
    }

    @Test
    void theNextBuildGoesOn() {
        assertEquals(0, Run.CURRENT.status(), Run.CURRENT::toString);
    }

    /**
     * The builds, run once and in order, with the state of the locks read right after each.
     */
    private static final class Run {

        private static final String LOCK = "/pnpm-lock.yaml";
        private static final List<String> MODULES = List.of("first", "second");
        private static final String POM = """
            <?xml version="1.0" encoding="UTF-8"?>
            <project xmlns="http://maven.apache.org/POM/4.0.0">
                <modelVersion>4.0.0</modelVersion>

                <parent>
                    <groupId>eu.ciechanowiec</groupId>
                    <artifactId>airness-parent</artifactId>
                    <version>@AIRNESS_VERSION@</version>
                </parent>

                <groupId>org.sample</groupId>
                <artifactId>reactor</artifactId>
                <version>1.0.0</version>
                <packaging>pom</packaging>

                <modules>
                    <module>first</module>
                    <module>second</module>
                </modules>

                <properties>
                    <airness.package.root>org.sample</airness.package.root>
                </properties>
            </project>
            """;

        private static final Consumer CASE = NodeLibraryFixtures.lockCase();
        private static final String OLD_LOCK = NodeLibraryFixtures.earlierLock();
        private static final Consumer REACTOR = reactor();
        private static final Execution CI = refreshed("ci", "true");
        private static final boolean CI_KEPT = kept();
        private static final Execution FORMAT = refreshed("format", "", "-Pformat");
        private static final boolean FORMAT_KEPT = kept();
        private static final Execution STALE = refreshed("stale", "");
        private static final boolean STALE_REFRESHED = MODULES.stream().allMatch(
            module -> AirnessNodePackage.locksIntegrityOf(
                AirnessNodePackage.packed(), REACTOR.directory().resolve(module + LOCK)
            )
        );
        private static final Execution CURRENT = refreshed("current", "");

        private static Consumer reactor() {
            Consumer reactor = Consumer.empty("node-reactor-lock-refresh")
                .write("pom.xml", PomEdits.ownMetadata(POM, "reactor"));
            MODULES.forEach(module -> add(reactor, module));
            return reactor;
        }

        private static void add(Consumer reactor, String module) {
            List.of("pom.xml", "package.json", "pnpm-workspace.yaml").forEach(
                copied -> reactor.copyFrom(CASE.directory().resolve(copied), module + "/" + copied)
            );
            reactor.edit(
                module + "/pom.xml", pom -> pom.replace(
                    "<artifactId>library</artifactId>", "<artifactId>" + module + "</artifactId>"
                )
            ).write(module + LOCK, OLD_LOCK);
        }

        private static boolean kept() {
            return MODULES.stream().allMatch(
                module -> REACTOR.read(module + LOCK).filter(OLD_LOCK::equals).isPresent()
            );
        }

        private static Execution refreshed(String name, String ci, String... options) {
            return NodeLibraryFixtures.refreshed(REACTOR, "node_reactor_lock_refresh_" + name, ci, options);
        }
    }
}
