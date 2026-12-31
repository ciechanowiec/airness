package eu.ciechanowiec.airness.maven.node;

import eu.ciechanowiec.airness.maven.DirectoryTree;
import eu.ciechanowiec.airness.maven.node.registry.HarnessLock;
import eu.ciechanowiec.airness.maven.npm.NodeTools;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugin.logging.Log;

/**
 * Refreshes a stale lockfile against the registry of the build, and then stops the build, because it rewrote a tracked
 * file. The next build runs on the refreshed lock.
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
     * Judges a lockfile, and refreshes a stale one unless the mode forbids it.
     *
     * @param lock  the lockfile beside the packages the registry serves
     * @param tools the toolchain's pnpm
     * @param logs  the directory the output of pnpm goes to
     * @throws IOException          when a file cannot be read or pnpm cannot be run
     * @throws MojoFailureException when the lock was stale, refreshed or not
     */
    void apply(HarnessLock lock, NodeTools tools, Path logs) throws IOException, MojoFailureException {
        List<String> problems = lock.problems();
        if (problems.isEmpty()) {
            this.log.info("The lockfile " + lock.file() + " records the version and integrity of each served tarball");
        } else if (this.mode == Mode.REFUSE) {
            throw failure(
                problems, "CI refreshes no lock. Build on your own machine, where the build refreshes it, and commit"
                    + " the lockfile."
            );
        } else {
            problems.forEach(this.log::info);
            this.repair(lock, tools, logs);
        }
    }

    private void repair(HarnessLock lock, NodeTools tools, Path logs) throws IOException, MojoFailureException {
        if (this.mode == Mode.KEEP) {
            this.log.info(
                "This run only formats, so it leaves the lock as it is. The next build that verifies refreshes it."
            );
        } else {
            this.refresh(lock, tools, logs);
        }
    }

    private void refresh(HarnessLock lock, NodeTools tools, Path logs) throws IOException, MojoFailureException {
        Path output = Files.createDirectories(logs).resolve("lock-refresh.log");
        this.log.info("Refreshing it with " + tools.pnpm());
        // pnpm would resolve a package again from the document it cached for a registry address, which names the old
        // integrity, so each refresh has a cache of its own.
        Path cache = Files.createTempDirectory(logs, "pnpm-cache-");
        int exit = install(lock, tools, output, cache);
        AbstractNodeMojo.replay(output, this.log);
        if (exit != 0) {
            throw new MojoFailureException(
                "The refresh of " + lock.file() + " exited " + exit + "; its output is above and in " + output
            );
        }
        List<String> left = lock.problems();
        if (!left.isEmpty()) {
            throw failure(left, "The refresh did not repair the lock.");
        }
        throw new MojoFailureException(
            "Refreshed " + lock.file() + ", a tracked file, so this build stops here. Build again, and commit the"
                + " lockfile with the change that altered the served tarballs or the dependencies."
        );
    }

    // The cache holds hundreds of megabytes, so it goes whatever became of the install.
    private static int install(HarnessLock lock, NodeTools tools, Path output, Path cache) throws IOException {
        try {
            return tools.pnpm(INSTALL, lock.project(), output, Map.of("pnpm_config_cache_dir", cache.toString()));
        } finally {
            DirectoryTree.delete(cache);
        }
    }

    private static MojoFailureException failure(List<String> problems, String verdict) {
        return new MojoFailureException(
            Stream.concat(problems.stream(), Stream.of(verdict)).collect(Collectors.joining(System.lineSeparator()))
        );
    }

    /**
     * What a build may do with a stale lock.
     */
    enum Mode {

        /**
         * Refresh it and stop, as an ordinary build does.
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
