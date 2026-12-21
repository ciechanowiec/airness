package eu.ciechanowiec.airness.it.node;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.Harness;
import eu.ciechanowiec.airness.it.NodeProjectSteps;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;

/**
 * The lock case: the manifest, the workspace file, the lockfile and the {@code .npmrc} of the conforming node library,
 * whose lockfile records another {@code @airness/node} integrity, and the starts of the registry helper against it,
 * run once and in order: the helper refuses that lock and prints the refresh, starts once the refresh has run as
 * printed with the pinned pnpm, starts against a lockfile that resolves no {@code @airness/node} at the served version
 * or does not exist yet, refuses a lockfile that records an earlier {@code @airness/node} version than the one the
 * package.json beside it asks for, and serves the tarballs of every {@code --fresh} flag.
 */
@UtilityClass
final class NodeLockFixtures {

    private static final String LOCK = "pnpm-lock.yaml";

    /**
     * The lock case once every start of the registry helper has run, with each start's log under the start's name,
     * {@code stale-lock.yaml}, the lockfile that records another integrity, and {@code bumped}, a lockfile written
     * before a harness version bump beside the package.json that asks for the served version.
     *
     * @return the lock case
     */
    static Consumer lockCase() {
        return Registry.CASE;
    }

    /**
     * What became of a start of the registry helper, as {@link LockRegistry#outcome()} names it.
     *
     * @param name the start: {@code stale}, {@code current}, {@code other-version}, {@code missing} or {@code bumped}
     * @return the outcome
     */
    static String outcome(String name) {
        return Optional.ofNullable(Registry.OUTCOMES.get(name))
            .orElseThrow(() -> new IllegalArgumentException("the lock case has no start " + name));
    }

    /**
     * The lockfile-only install the helper prints for a stale lock, run as printed with the pinned pnpm.
     *
     * @return the finished install
     */
    static Execution printedRefresh() {
        return Registry.REFRESH;
    }

    /**
     * Whether the printed refresh succeeded and left the lockfile recording the integrity of the served tarball.
     *
     * @return whether it did
     */
    static boolean printedRefreshRecordsTheServedIntegrity() {
        return Registry.REFRESHED;
    }

    /**
     * Whether a helper given two {@code --fresh} tarballs, the packed {@code @airness/node} and the same package
     * renamed, served both packages.
     *
     * @return whether it did
     */
    static boolean servesEveryFresh() {
        return Registry.REPEATED;
    }

    private static final class Registry {

        private static final int HTTP_OK = 200;
        private static final String SPECIFIER = "specifier: ";

        // Another well-formed integrity, the one of no bytes at all, where the lock records @airness/node.
        private static final String OTHER
            = "sha512-z4PhNX7vuL3xVChQ1m2AB9Yg5AULVxXcg/SpIdNs6c5H0NE8XYXysP+DGNKHfuwvY7kxvUdBeoGlODJ6+SfaPg==";
        private static final Pattern RECORDED = Pattern.compile(
            "('@airness/node@[^']+':\\s*\\n\\s*resolution: \\{integrity: )[^,}\\s]+"
        );

        private static final Consumer CASE = staled(NodeLibraryFixtures.lockCase());
        private static final String STALE = started(CASE, "stale", LOCK);
        private static final Execution REFRESH = refreshed();
        private static final boolean REFRESHED = REFRESH.status() == 0
            && AirnessNodePackage.locksIntegrityOf(AirnessNodePackage.packed(), CASE.directory().resolve(LOCK));
        private static final String CURRENT = started(CASE, "current", LOCK);
        // The stale integrity kept, but under another version: the comparison is by exact name@version.
        private static final String OTHER_VERSION = started(CASE, "other-version", "other-version/" + LOCK);
        private static final String MISSING = started(CASE, "missing", "missing/" + LOCK);
        private static final String BUMPED = started(bumped(), "bumped", "bumped/" + LOCK);
        private static final boolean REPEATED = repeated(NodeProjectSteps.project(CASE, "repeated"));
        private static final Map<String, String> OUTCOMES = Map.of(
            "stale", STALE, "current", CURRENT, "other-version", OTHER_VERSION, "missing", MISSING, "bumped", BUMPED
        );

        private static Consumer staled(Consumer lockCase) {
            lockCase.edit(LOCK, Registry::otherIntegrity);
            lockCase.copyFrom(lockCase.directory().resolve(LOCK), "stale-lock.yaml");
            String lockfile = lockCase.read(LOCK).orElseThrow();
            String served = "@airness/node@" + Harness.version();
            if (!lockfile.contains(served)) {
                throw new IllegalStateException("the fixture lockfile names no @airness/node at the served version");
            }
            return lockCase.write("other-version/" + LOCK, lockfile.replace(served, "@airness/node@0.0.0-other"));
        }

        private static String otherIntegrity(String lockfile) {
            Matcher recorded = RECORDED.matcher(lockfile);
            List<MatchResult> found = recorded.results().toList();
            if (found.size() != 1) {
                throw new IllegalStateException("the fixture lockfile records no @airness/node integrity");
            }
            return recorded.replaceAll(match -> Matcher.quoteReplacement(match.group(1) + OTHER));
        }

        // A lock written before a harness version bump: the package.json beside it asks for the served version, but
        // the lock still records the earlier one, so a frozen install would refuse the package.json.
        private static Consumer bumped() {
            CASE.copyFrom(CASE.directory().resolve("package.json"), "bumped/package.json");
            String lockfile = CASE.read(LOCK).orElseThrow();
            if (!lockfile.contains(SPECIFIER + Harness.version())) {
                throw new IllegalStateException("the fixture lockfile records no specifier of the served version");
            }
            return CASE.write("bumped/" + LOCK, lockfile.replace(Harness.version(), "0.0.1-earlier"));
        }

        // The printed refresh, run as printed with the pinned pnpm against the registry the fixtures install from,
        // which the scope line of the copied .npmrc names.
        @SneakyThrows
        private static Execution refreshed() {
            Path cache = Files.createTempDirectory(Harness.scratch(), ".pnpm-refresh-");
            return Execution.run(
                "node_lock_printed_refresh", CASE.directory(), Map.of(
                    "PATH", NodeProjectSteps.toolchainPath(),
                    "pnpm_config_manage_package_manager_versions", "false",
                    "pnpm_config_store_dir", Harness.scratch().resolve(".pnpm-store").toString(),
                    "pnpm_config_cache_dir", cache.toString()
                ), List.of(
                    Harness.onPath("pnpm").toString(), "install", "--lockfile-only", "--fix-lockfile",
                    "--ignore-scripts"
                )
            );
        }

        @SneakyThrows
        private static String started(Consumer lockCase, String name, String lockfile) {
            List<String> arguments = List.of(
                "--fresh", AirnessNodePackage.packed().toString(), "--lockfile",
                lockCase.directory().resolve(lockfile).toString()
            );
            try (LockRegistry helper = LockRegistry.start(lockCase.directory(), name, arguments)) {
                return helper.outcome();
            }
        }

        // A second --fresh adds its tarball to the ones before it, so a build that names each harness package with a
        // flag of its own serves every one. The second package is the packed @airness/node renamed.
        @SneakyThrows
        private static boolean repeated(Consumer repeated) {
            Path second = repeated.directory().resolve("second.tgz");
            NodeProjectSteps.python(
                repeated, "node_lock_rename_tarball", List.of(
                    Harness.fixture("node/rename-packed-tarball.py").toString(), AirnessNodePackage.packed().toString(),
                    second.toString()
                )
            );
            List<String> arguments = List.of(
                "--fresh", AirnessNodePackage.packed().toString(), "--fresh", second.toString()
            );
            try (LockRegistry helper = LockRegistry.start(repeated.directory(), "registry", arguments)) {
                String port = helper.port();
                return !port.isEmpty() && answers(port, "@airness%2fnode")
                    && answers(port, "@airness%2frepeated-fixture");
            }
        }

        @SneakyThrows
        private static boolean answers(String port, String name) {
            URI address = URI.create("http://127.0.0.1:" + port + "/" + name);
            try (HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).build()) {
                return client.send(HttpRequest.newBuilder(address).build(), HttpResponse.BodyHandlers.discarding())
                    .statusCode() == HTTP_OK;
            } catch (IOException _) {
                return false;
            }
        }
    }
}
