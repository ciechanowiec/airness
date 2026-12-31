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
        this.apply(LockRefresh.Mode.REFUSE, REFRESHING);
        assertFalse(this.ranPnpm());
    }

    @Test
    @SneakyThrows
    void leavesAStaleLockAloneWhileFormatting() {
        this.apply(LockRefresh.Mode.KEEP, REFRESHING);
        assertFalse(this.ranPnpm());
        assertFalse(Files.exists(this.directory.resolve("pnpm-lock.yaml")));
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

    private boolean ranPnpm() {
        return Files.exists(this.directory.resolve("pnpm.args"));
    }

    private MojoFailureException refused(LockRefresh.Mode mode, String pnpm) {
        return assertThrows(MojoFailureException.class, () -> this.apply(mode, pnpm));
    }

    @SneakyThrows
    private void apply(LockRefresh.Mode mode, String script) {
        Path pnpm = Files.writeString(this.directory.resolve("pnpm"), script);
        Files.setPosixFilePermissions(pnpm, PosixFilePermissions.fromString("rwxr-xr-x"));
        NodeTools tools = new NodeTools(this.directory.resolve("node"), pnpm, Duration.ofMinutes(1));
        new LockRefresh(mode, new SystemStreamLog()).apply(
            new HarnessLock(this.directory, List.of()), tools, this.directory.resolve("logs")
        );
    }
}
