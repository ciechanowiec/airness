package eu.ciechanowiec.airness.it.node;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.node.ObjectNode;
import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.ConsumerSteps;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.Harness;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("node")
@ResourceLock("node")
class NodeLockRefreshTest {

    @Test
    void theLockRefreshRefusesAStaleLockInCi() {
        assertNotEquals(0, Run.CI.status(), Run.CI::toString);
        assertTrue(Run.CI_KEPT, "it rewrote the lock under CI=true");
    }

    @Test
    void theCiRefusalSaysCiRefreshesNoLock() {
        assertTrue(Run.CI.matches("CI refreshes no lock"), Run.CI::toString);
    }

    @Test
    void aFormatRunLeavesAStaleLockToTheNextBuild() {
        assertEquals(0, Run.FORMAT.status(), Run.FORMAT::toString);
        assertTrue(Run.FORMAT.matches("This run only formats"), Run.FORMAT::toString);
        assertTrue(Run.FORMAT_KEPT, "it rewrote the lock in a format run");
    }

    @Test
    void aPeerPnpmInstallsLeavesTheRefreshedLockCurrent() {
        assertTrue(Run.PEER.matches("so this build stops here[.] Build again"), Run.PEER::toString);
    }

    @Test
    void aProjectThatNamesALiveRegistryIsLeftToIt() {
        assertEquals(0, Run.ROUTED.status(), Run.ROUTED::toString);
        assertFalse(Run.ROUTED.matches("Serving "), Run.ROUTED::toString);
        assertTrue(Run.ROUTED_KEPT, "it rewrote the lock or the .npmrc of a project it does not serve");
    }

    @Test
    void aRouteThatACommitWouldCarryIsRefused() {
        assertNotEquals(0, Run.COMMITTABLE.status(), Run.COMMITTABLE::toString);
        assertTrue(Run.COMMITTABLE.matches("[.]npmrc, which Git must ignore"), Run.COMMITTABLE::toString);
        assertFalse(Run.COMMITTABLE.matches("Serving "), Run.COMMITTABLE::toString);
    }

    @Test
    void theLockRefreshRefreshesAStaleLockAndStopsTheBuild() {
        assertNotEquals(0, Run.STALE.status(), Run.STALE::toString);
        assertTrue(Run.STALE_REFRESHED, Run.STALE::toString);
    }

    @Test
    void theRouteToTheRegistryGoesWithTheBuild() {
        assertTrue(Run.STALE.matches("Serving .*airness-node-.*[.]tgz until this build ends"), Run.STALE::toString);
        assertEquals(Optional.empty(), Run.ROUTE_LEFT);
    }

    @Test
    void theLockRefreshSaysToBuildAgain() {
        assertTrue(Run.STALE.matches("so this build stops here[.] Build again"), Run.STALE::toString);
    }

    @Test
    void theLockRefreshLeavesACurrentLockAndLetsTheBuildGoOn() {
        assertEquals(0, Run.CURRENT.status(), Run.CURRENT::toString);
    }

    @Test
    void theLockRefreshResolvesAMergeConflictInTheLock() {
        assertNotEquals(0, Run.CONFLICT.status(), Run.CONFLICT::toString);
        assertTrue(Run.CONFLICT_RESOLVED, Run.CONFLICT::toString);
    }

    @Test
    void theLockRefreshDropsADependencyPackageJsonNoLongerNames() {
        assertNotEquals(0, Run.REMOVED.status(), Run.REMOVED::toString);
        assertTrue(Run.REMOVED_DROPPED, Run.REMOVED::toString);
    }

    @Test
    void theLockRefreshNamesTheDependencyItDropped() {
        assertTrue(
            Run.REMOVED.matches(
                "left-pad in importer [.]: the lockfile records specifier 1[.]3[.]0, but its package[.]json no longer"
                    + " names it"
            ),
            Run.REMOVED::toString
        );
    }

    @Test
    void theLockRefreshFollowsADependencyIntoAnotherKind() {
        assertNotEquals(0, Run.MOVED.status(), Run.MOVED::toString);
        assertTrue(Run.MOVED_FOLLOWED, Run.MOVED::toString);
    }

    @Test
    void theLockRefreshNamesTheDependencyThatMoved() {
        assertTrue(
            Run.MOVED.matches(
                "in importer [.]: its package[.]json names it under devDependencies, but the lockfile records it under"
                    + " dependencies"
            ),
            Run.MOVED::toString
        );
    }

    @Test
    void theLockRefreshMovesALockOntoTheServedAirnessNodeVersion() {
        assertNotEquals(0, Run.BUMPED.status(), Run.BUMPED::toString);
        assertTrue(Run.BUMPED_MOVED, Run.BUMPED::toString);
    }

    @Test
    void theLockRefreshWritesAMissingLockAndStopsTheBuild() {
        assertNotEquals(0, Run.MISSING.status(), Run.MISSING::toString);
        assertTrue(Run.MISSING_WRITTEN, Run.MISSING::toString);
    }

    /**
     * The goal the generic parent binds before the frozen install, run on a copy of the conforming node library, once
     * and in order, with the state of the lock read right after each run. With the CI variable set it refuses the
     * stale lock and leaves it as it is. Without it, it refreshes a stale lock, one a merge left with conflict
     * markers, one written before a dependency was removed or moved, or before a harness version bump, and a missing
     * one, and fails, so the build stops on the tracked file it rewrote. Against the lock it wrote, it passes.
     */
    private static final class Run {

        private static final String LOCK = "pnpm-lock.yaml";
        private static final String STALE_LOCK = "stale-lock.yaml";
        private static final String ROOT_IMPORTER = "importers:\n\n  .:\n";
        private static final String REMOVED_DEPENDENCY
            = "    dependencies:\n      left-pad:\n        specifier: 1.3.0\n        version: 1.3.0\n";
        private static final Pattern RESOLUTION = Pattern.compile(
            "('@airness/node@[^']+':\\n)( {4}resolution: \\{integrity: [^}]+}\\n)"
        );

        // Another well-formed integrity, the one of no bytes at all, where the lock records @airness/node.
        private static final String OTHER
            = "sha512-z4PhNX7vuL3xVChQ1m2AB9Yg5AULVxXcg/SpIdNs6c5H0NE8XYXysP+DGNKHfuwvY7kxvUdBeoGlODJ6+SfaPg==";
        private static final Pattern RECORDED = Pattern.compile("(\\{integrity: )[^,}\\s]+");

        private static final Consumer CASE = NodeLibraryFixtures.lockCase();
        private static final String CURRENT_LOCK = CASE.read(LOCK).orElseThrow();
        private static final Consumer AUTO = auto();
        private static final Execution CI = refreshed(AUTO, "ci", "true");
        private static final boolean CI_KEPT = AUTO.read(LOCK).equals(CASE.read(STALE_LOCK));
        private static final Execution FORMAT = refreshed(AUTO, "format", "", "-Pformat");
        private static final boolean FORMAT_KEPT = AUTO.read(LOCK).equals(CASE.read(STALE_LOCK));
        private static final Execution STALE = refreshed(AUTO, "stale", "");
        private static final boolean STALE_REFRESHED = locked();
        private static final Optional<String> ROUTE_LEFT = AUTO.read(".npmrc");
        private static final Execution CURRENT = refreshed(AUTO, "current", "");
        // Both sides of a merge, each with its own @airness/node integrity, as two branches that changed airness-node
        // leave them.
        private static final Execution CONFLICT = refreshed(AUTO.edit(LOCK, Run::conflicted), "conflict", "");
        private static final boolean CONFLICT_RESOLVED = !AUTO.fileMatches(LOCK, "^<<<<<<<") && locked();
        // A lock written before a dependency was removed, which still records a specifier for it although
        // package.json no longer names it.
        private static final Execution REMOVED = refreshed(AUTO.edit(LOCK, Run::withRemovedDependency), "removed", "");
        private static final boolean REMOVED_DROPPED = !AUTO.fileMatches(LOCK, "left-pad") && locked();
        // A lock written before a dependency moved between devDependencies and dependencies at the same version.
        private static final Execution MOVED = refreshed(AUTO.edit(LOCK, Run::withMovedDependency), "moved", "");
        private static final boolean MOVED_FOLLOWED = AUTO.fileMatches(LOCK, "^ {4}devDependencies:$") && locked();
        // A lock written before a harness version bump, which records an earlier @airness/node version than the one
        // package.json asks for and the registry serves.
        private static final Execution BUMPED = refreshed(
            AUTO.write(LOCK, CURRENT_LOCK.replace(Harness.version(), "0.0.1-earlier")), "bumped", ""
        );
        private static final boolean BUMPED_MOVED = !AUTO.fileMatches(LOCK, "0[.]0[.]1-earlier") && locked();
        // A node project's first build, before anything wrote its lock.
        private static final Execution MISSING = refreshed(AUTO.delete(LOCK), "missing", "");
        private static final boolean MISSING_WRITTEN = locked();
        // pnpm records a peer no other section names among the dependencies of the importer.
        private static final Execution PEER = refreshed(AUTO.editJson("package.json", Run::withPeer), "peer", "");
        // The registry the fixtures install from, which runs for as long as this suite does.
        private static final Execution ROUTED = refreshed(
            AUTO.write(".npmrc", CASE.read(".npmrc").orElseThrow()).write(LOCK, CASE.read(STALE_LOCK).orElseThrow()),
            "routed", ""
        );
        private static final boolean ROUTED_KEPT = AUTO.read(LOCK).equals(CASE.read(STALE_LOCK))
            && AUTO.read(".npmrc").equals(CASE.read(".npmrc"));
        // A repository whose .gitignore does not name the .npmrc.
        private static final Execution COMMITTABLE = refreshed(
            AUTO.delete(".npmrc").initialize(), "committable", ""
        );

        private static ObjectNode withPeer(ObjectNode manifest) {
            manifest.putObject("peerDependencies").put("left-pad", "1.3.0");
            return manifest;
        }

        private static Consumer auto() {
            CASE.write(STALE_LOCK, otherIntegrity(CURRENT_LOCK));
            Consumer auto = Consumer.empty("node-lock-refresh-auto");
            for (String copied : List.of("pom.xml", "package.json", "pnpm-workspace.yaml")) {
                auto.copyFrom(CASE.directory().resolve(copied), copied);
            }
            return auto.copyFrom(CASE.directory().resolve(STALE_LOCK), LOCK);
        }

        // The goal alone, run in the auto case under the CI value given.
        private static Execution refreshed(Consumer auto, String name, String ci, String... options) {
            return auto.maven(
                "node_lock_refresh_" + name, Map.of(
                    "CI", ci, "pnpm_config_store_dir", Harness.scratch().resolve(".pnpm-store").toString()
                ), Stream.concat(Stream.of(options), Stream.of("airness:harness-registry")).toArray(String[]::new)
            );
        }

        private static boolean locked() {
            return AirnessNodePackage.locksIntegrityOf(AirnessNodePackage.packed(), AUTO.directory().resolve(LOCK));
        }

        private static String otherIntegrity(String lockfile) {
            Matcher recorded = resolution(lockfile);
            String other = RECORDED.matcher(recorded.group(2))
                .replaceFirst(match -> Matcher.quoteReplacement(match.group(1) + OTHER));
            return lockfile.substring(0, recorded.start(2)) + other + lockfile.substring(recorded.end(2));
        }

        private static String conflicted(String lockfile) {
            String theirs = resolution(CASE.read(STALE_LOCK).orElseThrow()).group(2);
            Matcher ours = resolution(lockfile);
            String merged = "<<<<<<< ours\n" + ours.group(2) + "=======\n" + theirs + ">>>>>>> theirs\n";
            return lockfile.substring(0, ours.start(2)) + merged + lockfile.substring(ours.end(2));
        }

        private static Matcher resolution(String lockfile) {
            Matcher found = RESOLUTION.matcher(lockfile);
            if (!found.find()) {
                throw new IllegalStateException("the lockfile records no @airness/node resolution");
            }
            return found;
        }

        private static String withRemovedDependency(String lockfile) {
            if (!lockfile.contains(ROOT_IMPORTER)) {
                throw new IllegalStateException("the fixture lockfile records no root importer");
            }
            return ConsumerSteps.replaceFirst(lockfile, ROOT_IMPORTER, ROOT_IMPORTER + REMOVED_DEPENDENCY);
        }

        private static String withMovedDependency(String lockfile) {
            String development = ROOT_IMPORTER + "    devDependencies:\n";
            if (!lockfile.contains(development)) {
                throw new IllegalStateException("the fixture lockfile records no devDependencies of the root importer");
            }
            return ConsumerSteps.replaceFirst(lockfile, development, ROOT_IMPORTER + "    dependencies:\n");
        }
    }
}
