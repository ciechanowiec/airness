package eu.ciechanowiec.airness.maven.node;

import eu.ciechanowiec.airness.maven.DirectoryTree;
import eu.ciechanowiec.airness.maven.node.registry.HarnessLock;
import eu.ciechanowiec.airness.maven.npm.NodeTools;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugin.logging.Log;

/**
 * Refreshes stale lockfiles against the registry of the build, and then stops the build once, because it rewrote
 * tracked files. The next build runs on the refreshed locks.
 *
 * @param mode what the build may do with a stale lock
 * @param log  the build log
 */
record LockRefresh(Mode mode, Log log) {

    // Without the flag pnpm keeps an integrity the lockfile already records.
    private static final List<String> INSTALL = List.of(
        "install", "--lockfile-only", "--fix-lockfile", "--ignore-scripts", NodeDependenciesMojo.NO_PNPMFILE
    );

    /**
     * Judges lockfiles, and answers the stale ones the build is to refresh.
     *
     * @param locks the lockfiles
     * @return the stale lockfiles, none when the mode leaves them as they are
     * @throws IOException          when a file cannot be read
     * @throws MojoFailureException when a lock is stale and the mode refuses it
     */
    List<ServedLock> stale(Iterable<ServedLock> locks) throws IOException, MojoFailureException {
        List<ServedLock> stale = new ArrayList<>();
        for (ServedLock each : locks) {
            if (this.refreshes(each.lock())) {
                stale.add(each);
            }
        }
        return List.copyOf(stale);
    }

    private boolean refreshes(HarnessLock lock) throws IOException, MojoFailureException {
        List<String> problems = lock.problems();
        if (problems.isEmpty()) {
            this.log.info("The lockfile " + lock.file() + " records the version and integrity of each served tarball");
            return false;
        }
        if (this.mode == Mode.REFUSE) {
            throw new MojoFailureException(
                joined(
                    problems, "CI refreshes no lock. Build on your own machine, where the build refreshes it, and"
                        + " commit the lockfile."
                )
            );
        }
        problems.forEach(this.log::info);
        if (this.mode == Mode.KEEP) {
            this.log.info(
                "This run only formats, so it leaves the lock as it is. The next build that verifies refreshes it."
            );
        }
        return this.mode == Mode.REFRESH;
    }

    /**
     * Refreshes every stale lockfile, also after the refresh of one failed, and stops the build.
     *
     * @param stale the stale lockfiles, at least one
     * @param tools the toolchain's pnpm
     * @throws MojoFailureException always, naming each lockfile it refreshed and each it could not
     */
    void refresh(Iterable<ServedLock> stale, NodeTools tools) throws MojoFailureException {
        List<String> refreshed = new ArrayList<>();
        List<String> failures = new ArrayList<>();
        for (ServedLock each : stale) {
            this.failure(each, tools)
                .ifPresentOrElse(failures::add, () -> refreshed.add(each.lock().file().toString()));
        }
        String verdict = refreshed.isEmpty() ? "No lockfile was refreshed."
            : "Refreshed " + String.join(", ", refreshed) + ", so this build stops here. Build again, and commit what"
                + " it refreshed with the change that altered the served tarballs or the dependencies.";
        throw new MojoFailureException(joined(failures, verdict));
    }

    // Why a lockfile is still stale, or nothing once it is current.
    private Optional<String> failure(ServedLock stale, NodeTools tools) {
        try {
            return this.refreshed(stale, tools);
        } catch (IOException exception) {
            return Optional.of("Could not refresh " + stale.lock().file() + ": " + exception);
        }
    }

    private Optional<String> refreshed(ServedLock stale, NodeTools tools) throws IOException {
        HarnessLock lock = stale.lock();
        Path output = Files.createDirectories(stale.logs()).resolve("lock-refresh.log");
        this.log.info("Refreshing " + lock.file() + " with " + tools.pnpm());
        // pnpm would resolve a package again from the document it cached for a registry address, which names the old
        // integrity, so each refresh has a cache of its own.
        Path cache = Files.createTempDirectory(stale.logs(), "pnpm-cache-");
        int exit = install(lock, tools, output, cache);
        AbstractNodeMojo.replay(output, this.log);
        if (exit != 0) {
            return Optional.of(
                "The refresh of " + lock.file() + " exited " + exit + "; its output is above and in " + output
            );
        }
        List<String> left = lock.problems();
        return left.isEmpty() ? Optional.empty() : Optional.of(joined(left, "The refresh did not repair the lock."));
    }

    // The cache holds hundreds of megabytes, so it goes whatever became of the install.
    private static int install(HarnessLock lock, NodeTools tools, Path output, Path cache) throws IOException {
        try {
            return tools.pnpm(INSTALL, lock.project(), output, Map.of("pnpm_config_cache_dir", cache.toString()));
        } finally {
            DirectoryTree.delete(cache);
        }
    }

    private static String joined(List<String> lines, String last) {
        return Stream.concat(lines.stream(), Stream.of(last)).collect(Collectors.joining(System.lineSeparator()));
    }

    /**
     * What a build may do with a stale lock.
     */
    enum Mode {

        /**
         * Refresh every stale lock and stop, as an ordinary build does.
         */
        REFRESH,

        /**
         * Name it and go on, as a run that only formats does.
         */
        KEEP,

        /**
         * Fail, as a build in CI does, so a branch whose committed lock is stale cannot pass.
         */
        REFUSE
    }
}
