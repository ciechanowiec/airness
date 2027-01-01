package eu.ciechanowiec.airness.maven.node;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.maven.node.registry.HarnessLock;
import eu.ciechanowiec.airness.maven.npm.NodeTools;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.List;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugin.logging.SystemStreamLog;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * What a build does with a lockfile that does not exist yet, which it treats as a stale one, with a pnpm of the test's
 * own.
 */
class LockRefreshTest {

    private static final String LOCK = "pnpm-lock.yaml";

    // Records its arguments and the cache it was given, and writes a lock that records no dependency.
    private static final String REFRESHING = """
        #!/bin/sh
        printf '%s\\n%s\\n' "$*" "$pnpm_config_cache_dir" > pnpm.args
        printf 'importers: {}\\n' > pnpm-lock.yaml
        """;

    @TempDir
    private Path directory;

    @Test
    @SneakyThrows
    void refreshesAStaleLockWithAFreshCacheAndStopsTheBuild() {
        MojoFailureException stop = this.refused(LockRefresh.Mode.REFRESH, REFRESHING);
        assertTrue(stop.toString().contains("so this build stops here. Build again"), stop::toString);
        List<String> recorded = Files.readAllLines(this.directory.resolve("pnpm.args"));
        assertEquals("install --lockfile-only --fix-lockfile --ignore-scripts --ignore-pnpmfile", recorded.getFirst());
        assertTrue(recorded.getLast().startsWith(this.directory.resolve("logs").toString()), recorded::toString);
        assertFalse(Files.exists(Path.of(recorded.getLast())), "the cache goes with the refresh");
    }

    @Test
    @SneakyThrows
    void letsTheBuildGoOnWithACurrentLock() {
        this.refused(LockRefresh.Mode.REFRESH, REFRESHING);
        Files.delete(this.directory.resolve("pnpm.args"));
        this.apply(LockRefresh.Mode.REFUSE);
        assertFalse(this.ranPnpm());
    }

    @Test
    @SneakyThrows
    void leavesAStaleLockAloneWhileFormatting() {
        this.apply(LockRefresh.Mode.KEEP);
        assertFalse(this.ranPnpm());
        assertFalse(Files.exists(this.directory.resolve(LOCK)));
    }

    @Test
    void refusesAStaleLockInCiAndLeavesItAsItIs() {
        MojoFailureException refusal = this.refused(LockRefresh.Mode.REFUSE, REFRESHING);
        assertTrue(refusal.toString().contains("does not exist yet"), refusal::toString);
        assertTrue(refusal.toString().contains("CI refreshes no lock"), refusal::toString);
        assertFalse(this.ranPnpm());
    }

    @Test
    void namesTheOutputOfARefreshThatFails() {
        MojoFailureException failure = this.refused(LockRefresh.Mode.REFRESH, "#!/bin/sh\nexit 3\n");
        assertTrue(failure.toString().contains("exited 3"), failure::toString);
        assertTrue(failure.toString().contains("lock-refresh.log"), failure::toString);
    }

    @Test
    void namesWhatARefreshDidNotRepair() {
        MojoFailureException failure = this.refused(LockRefresh.Mode.REFRESH, "#!/bin/sh\nexit 0\n");
        assertTrue(failure.toString().contains("The refresh did not repair the lock"), failure::toString);
    }

    @Test
    @SneakyThrows
    void refreshesEveryStaleLockBeforeItStopsTheBuildOnce() {
        Path shop = Files.createDirectory(this.directory.resolve("shop"));
        Path site = Files.createDirectory(this.directory.resolve("site"));
        MojoFailureException stop = this.refused(LockRefresh.Mode.REFRESH, REFRESHING, shop, site);
        for (Path project : List.of(shop, site)) {
            assertTrue(Files.exists(project.resolve(LOCK)), () -> project + " was left to another build");
            assertTrue(stop.toString().contains(project.resolve(LOCK).toString()), stop::toString);
        }
        this.apply(LockRefresh.Mode.REFUSE, REFRESHING, shop, site);
    }

    @Test
    @SneakyThrows
    void refreshesTheOtherLocksAfterOneRefreshFails() {
        Path broken = Files.createDirectory(this.directory.resolve("broken"));
        Path site = Files.createDirectory(this.directory.resolve("site"));
        MojoFailureException stop = this.refused(
            LockRefresh.Mode.REFRESH, REFRESHING.replace(
                "printf '%s", "case $PWD in */broken) exit 3;; esac\nprintf '%s"
            ),
            broken, site
        );
        assertTrue(stop.toString().contains(broken.resolve(LOCK) + " exited 3"), stop::toString);
        assertTrue(stop.toString().contains("Refreshed " + site.resolve(LOCK)), stop::toString);
    }

    @Test
    @SneakyThrows
    void refreshesTheOtherLocksWhenOneCannotBeWrittenAbout() {
        Path blocked = Files.createDirectory(this.directory.resolve("blocked"));
        Files.createFile(blocked.resolve("logs"));
        Path site = Files.createDirectory(this.directory.resolve("site"));
        MojoFailureException stop = this.refused(LockRefresh.Mode.REFRESH, REFRESHING, blocked, site);
        assertTrue(stop.toString().contains("Could not refresh " + blocked.resolve(LOCK)), stop::toString);
        assertTrue(stop.toString().contains("Refreshed " + site.resolve(LOCK)), stop::toString);
    }

    private boolean ranPnpm() {
        return Files.exists(this.directory.resolve("pnpm.args"));
    }

    private MojoFailureException refused(LockRefresh.Mode mode, String pnpm) {
        return this.refused(mode, pnpm, this.directory);
    }

    private MojoFailureException refused(LockRefresh.Mode mode, String pnpm, Path... projects) {
        return assertThrows(MojoFailureException.class, () -> this.apply(mode, pnpm, projects));
    }

    private void apply(LockRefresh.Mode mode) {
        this.apply(mode, REFRESHING, this.directory);
    }

    // What the goal does with the locks of one build: it judges them, and refreshes what the mode has it refresh.
    @SneakyThrows
    private void apply(LockRefresh.Mode mode, String script, Path... projects) {
        Path pnpm = Files.writeString(this.directory.resolve("pnpm"), script);
        Files.setPosixFilePermissions(pnpm, PosixFilePermissions.fromString("rwxr-xr-x"));
        NodeTools tools = new NodeTools(this.directory.resolve("node"), pnpm, Duration.ofMinutes(1));
        LockRefresh refresh = new LockRefresh(mode, new SystemStreamLog());
        List<ServedLock> stale = refresh.stale(
            Stream.of(projects)
                .map(project -> new ServedLock(new HarnessLock(project, List.of()), project.resolve("logs"))).toList()
        );
        if (!stale.isEmpty()) {
            refresh.refresh(stale, tools);
        }
    }
}
