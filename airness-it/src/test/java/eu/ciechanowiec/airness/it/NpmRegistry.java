package eu.ciechanowiec.airness.it;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import lombok.SneakyThrows;

/**
 * A registry on a local port that serves the {@code @airness/node} tarball this build packed as a fresh release, any
 * further tarballs a case names beside it, and the scripted packages under {@code airness-it/fixtures/node-packages}
 * as old releases. A consumer's node project installs {@code @airness/node} from it and every other package from the
 * public registry.
 */
public final class NpmRegistry {

    private static final Duration STARTUP = Duration.ofSeconds(30);
    private static final String SCRIPT
        = "airness-assets/src/main/resources/airness/project-files/node/.airness/npm-registry.py.asset";

    private final String address;

    private NpmRegistry(String address) {
        this.address = address;
    }

    /**
     * The registry every node case shares, started once per run.
     *
     * @return the registry
     */
    public static NpmRegistry shared() {
        return Shared.REGISTRY;
    }

    /**
     * A registry of its own that also serves the named tarballs as fresh releases, such as a stack layer's packages.
     *
     * @param fresh the further tarballs
     * @return the started registry
     */
    @SneakyThrows
    public static NpmRegistry serving(List<Path> fresh) {
        Path staging = Files.createTempDirectory(Harness.scratch(), ".npm-registry-");
        Path archive = staging.resolve("airness-node.tgz");
        Path packed = Harness.repository().resolve(
            "airness-node/target/airness-node-" + Harness.version() + ".tgz"
        );
        Files.copy(packed, archive);
        List<String> old = oldPackages(staging);
        Path port = staging.resolve("port");
        List<String> command = Stream.of(
            Stream.of("python3", Harness.repository().resolve(SCRIPT).toString(), "--port-file", port.toString()),
            Stream.of("--fresh", archive.toString()), fresh.stream().map(Path::toString),
            Stream.of("--old"), old.stream()
        ).flatMap(stream -> stream).toList();
        Path log = staging.resolve("registry.log");
        Process process = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log.toFile()).start();
        Runtime.getRuntime().addShutdownHook(Thread.ofVirtual().unstarted(process::destroy));
        return new NpmRegistry("http://127.0.0.1:" + awaitPort(staging, port, log) + "/");
    }

    /**
     * Whether the installs of this run kept their packages in the run's own cache and store, which pnpm reads from
     * its {@code pnpm_config_} variables only and ignores silently under any other name.
     *
     * @return whether both hold a file
     */
    public static boolean cacheAndStoreOfTheRunHold() {
        return Stream.of(".pnpm-store", ".pnpm-cache").map(Harness.scratch()::resolve)
            .allMatch(NpmRegistry::holdsAFile);
    }

    /**
     * Its address.
     *
     * @return the address, ending with a slash
     */
    String address() {
        return this.address;
    }

    /**
     * Installs a node project's dependencies with the toolchain's pnpm, {@code @airness/node} from this registry by the
     * scoped line the project's {@code .npmrc} is given and every other package from the public registry, without
     * running a script. The cache and the store are the run's own, so a port an earlier run used cannot hand back the
     * integrity of an earlier build, and the lockfile is written anew, never frozen.
     *
     * @param project the node project
     * @throws IOException when the installation fails
     */
    public void install(Consumer project) throws IOException {
        project.write(".npmrc", "@airness:registry=" + this.address + "\n");
        Execution installed = Execution.run(
            project.directory().getFileName() + "_pnpm_install", project.directory(), Map.of(
                "pnpm_config_manage_package_manager_versions", "false",
                "pnpm_config_cache_dir", Harness.scratch().resolve(".pnpm-cache").toString(),
                "pnpm_config_store_dir", Harness.scratch().resolve(".pnpm-store").toString()
            ), List.of("pnpm", "install", "--no-frozen-lockfile", "--ignore-scripts")
        );
        if (installed.status() != 0) {
            throw new IOException(
                "installing the dependencies of " + project.directory() + " failed" + System.lineSeparator() + installed
            );
        }
    }

    private static List<String> oldPackages(Path staging) throws IOException {
        List<Path> packages = fixturePackages();
        for (Path fixture : packages) {
            Path packageStaging = Files.createDirectories(
                staging.resolve("packages").resolve(fixture.getFileName().toString())
            );
            Execution.require(
                "registry_copy_" + fixture.getFileName(), staging,
                List.of("cp", "-R", fixture + "/.", packageStaging.resolve("package").toString())
            );
            Execution.require(
                "registry_pack_" + fixture.getFileName(), staging,
                List.of("tar", "-czf", packageStaging + ".tgz", "-C", packageStaging.toString(), "package")
            );
        }
        return packages.stream().map(fixture -> staging.resolve("packages").resolve(fixture.getFileName() + ".tgz"))
            .map(Path::toString).toList();
    }

    private static List<Path> fixturePackages() throws IOException {
        try (Stream<Path> listed = Files.list(Harness.fixture("node-packages"))) {
            return listed.sorted().toList();
        }
    }

    // The registry writes the port it bound into the port file once it serves, so the wait is on that file's creation,
    // bounded by the startup time.
    private static String awaitPort(Path staging, Path port, Path log) throws IOException, InterruptedException {
        Instant deadline = Instant.now().plus(STARTUP);
        try (WatchService watch = port.getFileSystem().newWatchService()) {
            staging.register(watch, StandardWatchEventKinds.ENTRY_CREATE);
            while (pending(port)) {
                Optional<WatchKey> event = nextEvent(watch, deadline);
                if (event.isEmpty() && pending(port)) {
                    throw new IOException(
                        "the @airness/node registry did not start" + System.lineSeparator() + Files.readString(log)
                    );
                }
                event.ifPresent(NpmRegistry::rearm);
            }
        }
        return Files.readString(port).strip();
    }

    private static Optional<WatchKey> nextEvent(WatchService watch, Instant deadline) throws InterruptedException {
        Duration left = Duration.between(Instant.now(), deadline);
        return left.isNegative() ? Optional.empty()
            : Optional.ofNullable(watch.poll(left.toMillis(), TimeUnit.MILLISECONDS));
    }

    // Whether the registry has yet to write its port.
    private static boolean pending(Path port) throws IOException {
        return !Files.isRegularFile(port) || Files.size(port) == 0;
    }

    private static void rearm(WatchKey key) {
        key.pollEvents();
        key.reset();
    }

    @SneakyThrows
    private static boolean holdsAFile(Path directory) {
        if (!Files.isDirectory(directory)) {
            return false;
        }
        try (Stream<Path> paths = Files.walk(directory)) {
            return paths.anyMatch(Files::isRegularFile);
        }
    }

    private static final class Shared {

        private static final NpmRegistry REGISTRY = serving(List.of());
    }
}
