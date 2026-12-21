package eu.ciechanowiec.airness.it.node;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.ConsumerSteps;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.Harness;
import eu.ciechanowiec.airness.it.NodeProjectSteps;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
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
    void theLockRefreshRefreshesAStaleLockAndStopsTheBuild() {
        assertNotEquals(0, Run.STALE.status(), Run.STALE::toString);
        assertTrue(Run.STALE_REFRESHED, Run.STALE::toString);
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
     * The refresh a build binds before its frozen install, run in the auto case against the registry the fixtures
     * install from, with the pinned pnpm, once and in order, with the state of the lock read right after each run.
     * With the CI variable set it refuses the stale lock and leaves it as it is. Without it, it refreshes a stale
     * lock, one a merge left with conflict markers, one written before a dependency was removed or moved, or before a
     * harness version bump, and exits with an error, so the build stops on the tracked file it rewrote. Against the
     * lock it wrote, it exits 0.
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

        private static final Consumer CASE = NodeLockFixtures.lockCase();
        private static final Consumer AUTO = auto();
        private static final Execution CI = refreshed(AUTO, "ci", "true");
        private static final boolean CI_KEPT = ConsumerSteps.sameContent(
            CASE.directory().resolve(STALE_LOCK), AUTO.directory().resolve(LOCK)
        );
        private static final Execution STALE = refreshed(AUTO, "stale", "");
        private static final boolean STALE_REFRESHED = locked();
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
            AUTO.copyFrom(CASE.directory().resolve("bumped/" + LOCK), LOCK), "bumped", ""
        );
        private static final boolean BUMPED_MOVED = !AUTO.fileMatches(LOCK, "0[.]0[.]1-earlier") && locked();
        // A node project's first build, before anything wrote its lock.
        private static final Execution MISSING = refreshed(AUTO.delete(LOCK), "missing", "");
        private static final boolean MISSING_WRITTEN = locked();

        private static Consumer auto() {
            Consumer auto = NodeProjectSteps.project(CASE, "auto");
            for (String copied : List.of("package.json", "pnpm-workspace.yaml", ".npmrc")) {
                auto.copyFrom(CASE.directory().resolve(copied), copied);
            }
            return auto.copyFrom(CASE.directory().resolve(STALE_LOCK), LOCK);
        }

        // The lock refresh in the auto case with the pinned pnpm, under the CI value given.
        private static Execution refreshed(Consumer auto, String name, String ci) {
            return Execution.run(
                "node_lock_refresh_" + name, auto.directory(), Map.of(
                    "CI", ci, "pnpm_config_store_dir", Harness.scratch().resolve(".pnpm-store").toString()
                ), List.of(
                    "python3", Harness.repository().resolve("airness-node/.airness/npm-registry.py").toString(),
                    "--refresh-with", Harness.onPath("pnpm").toString(), "--lockfile",
                    auto.directory().resolve(LOCK).toString(), "--fresh", AirnessNodePackage.packed().toString()
                )
            );
        }

        private static boolean locked() {
            return AirnessNodePackage.locksIntegrityOf(AirnessNodePackage.packed(), AUTO.directory().resolve(LOCK));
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
