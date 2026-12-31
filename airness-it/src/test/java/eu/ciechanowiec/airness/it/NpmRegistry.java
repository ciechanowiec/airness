package eu.ciechanowiec.airness.it;

import eu.ciechanowiec.airness.maven.node.registry.PackedPackage;
import eu.ciechanowiec.airness.maven.node.registry.TarballRegistry;
import eu.ciechanowiec.airness.maven.node.registry.TarballRegistry.Release;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import lombok.SneakyThrows;

/**
 * A registry on a local port that serves the {@code @airness/node} tarball this build packed as a fresh release, any
 * further tarballs a case names beside it, and the scripted packages under {@code airness-it/fixtures/node-packages}
 * as old releases. A consumer's node project installs {@code @airness/node} from it and every other package from the
 * public registry.
 */
public final class NpmRegistry {

    private static final Instant LONG_AGO = Instant.parse("2020-01-01T00:00:00Z");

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
        Instant now = Instant.now(Clock.systemUTC());
        List<Path> current = Stream.concat(Stream.of(archive), fresh.stream()).toList();
        List<Release> releases = Stream.concat(
            PackedPackage.all(current).stream().map(content -> new Release(content, now)),
            PackedPackage.all(oldPackages(staging)).stream().map(content -> new Release(content, LONG_AGO))
        ).toList();
        return new NpmRegistry(TarballRegistry.serving(releases).address().toString());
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

    private static List<Path> oldPackages(Path staging) throws IOException {
        List<Path> packages = fixturePackages();
        for (Path fixture : packages) {
            Path packageStaging = Files.createDirectories(
                staging.resolve("packages").resolve(fixture.getFileName().toString())
            );
            Execution.require(
                "registry_copy_" + fixture.getFileName(), staging,
                List.of("cp", "-R", fixture + "/.", packageStaging.resolve("package").toString())
            );
            NpmTarball.pack(packageStaging, Path.of(packageStaging + ".tgz"));
        }
        return packages.stream().map(fixture -> staging.resolve("packages").resolve(fixture.getFileName() + ".tgz"))
            .toList();
    }

    private static List<Path> fixturePackages() throws IOException {
        try (Stream<Path> listed = Files.list(Harness.fixture("node-packages"))) {
            return listed.sorted().toList();
        }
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
