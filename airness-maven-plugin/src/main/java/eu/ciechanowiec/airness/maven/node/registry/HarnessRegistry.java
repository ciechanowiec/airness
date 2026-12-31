package eu.ciechanowiec.airness.maven.node.registry;

import eu.ciechanowiec.airness.maven.AirnessCoordinates;
import eu.ciechanowiec.airness.maven.HarnessVersions;
import eu.ciechanowiec.airness.maven.LocalRepository;
import eu.ciechanowiec.airness.maven.node.registry.TarballRegistry.Release;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The registry a build serves a SNAPSHOT harness's npm packages from, together with the lines that route the packages
 * to it.
 *
 * <p>It adds a line to the {@code .npmrc} of each node project and removes the lines as it is closed, so no setting
 * outlives the registry it names, to fail a later install with a refused connection or to route the packages to
 * whatever binds the port next. An interrupted build closes it too, and one that is killed cannot.
 */
public final class HarnessRegistry implements AutoCloseable {

    private final TarballRegistry registry;
    private final List<PackedPackage> served;
    private final List<HarnessRoute> routes;
    private final AtomicBoolean closed;

    private HarnessRegistry(TarballRegistry registry, List<PackedPackage> served) {
        this.registry = registry;
        this.served = List.copyOf(served);
        this.routes = new ArrayList<>();
        this.closed = new AtomicBoolean();
    }

    /**
     * Where {@code mvn install} puts the tarball of a harness package.
     *
     * @param repository the local Maven repository
     * @param artifact   the artifact that attaches the tarball
     * @param version    the harness version
     * @return the tarball
     */
    public static Path tarball(LocalRepository repository, String artifact, String version) {
        return repository.file(
            Path.of(AirnessCoordinates.GROUP.replace('.', '/'), artifact, version, artifact + "-" + version + ".tgz")
        );
    }

    /**
     * The installed tarball of each harness package an application installs.
     *
     * @param repository the local Maven repository
     * @param installed  the packages the application's {@code package.json} installs
     * @param version    the harness version
     * @return the tarballs, ordered by package name
     */
    public static List<Path> tarballs(LocalRepository repository, Set<String> installed, String version) {
        return installed.stream()
            .sorted()
            .map(HarnessVersions::artifact)
            .flatMap(Optional::stream)
            .map(artifact -> tarball(repository, artifact, version))
            .toList();
    }

    /**
     * Starts the registry and routes the harness packages of node projects to it. The packages are dated now, as a
     * fresh release is.
     *
     * @param projects the directories of the node projects
     * @param tarballs the tarballs of the harness packages
     * @return the running registry
     * @throws IOException when a tarball is missing, or the registry cannot be started or routed to
     */
    public static HarnessRegistry start(Collection<Path> projects, List<Path> tarballs) throws IOException {
        Optional<Path> missing = tarballs.stream().filter(tarball -> !Files.isRegularFile(tarball)).findFirst();
        if (missing.isPresent()) {
            throw new IOException(missing.get() + " is missing. Install the local Airness artifacts first.");
        }
        Instant now = Instant.now(Clock.systemUTC());
        List<PackedPackage> served = PackedPackage.all(tarballs);
        HarnessRegistry started = new HarnessRegistry(
            TarballRegistry.serving(served.stream().map(content -> new Release(content, now)).toList()), served
        );
        // An interrupted build ends without closing anything, and only the hook runs then.
        Runtime.getRuntime().addShutdownHook(new Thread(started::close, "airness-harness-registry"));
        try {
            started.route(projects);
            return started;
        } catch (IOException | UncheckedIOException exception) {
            started.close();
            throw exception;
        }
    }

    private void route(Iterable<Path> projects) throws IOException {
        for (Path project : projects) {
            this.routes.add(HarnessRoute.add(project, this.registry.address()));
        }
    }

    /**
     * What it serves.
     *
     * @return the harness packages, in the order of their tarballs
     */
    public List<PackedPackage> served() {
        return this.served;
    }

    /**
     * Removes the lines and stops the registry, once, however often it is called.
     *
     * @throws UncheckedIOException when a line cannot be removed
     */
    @Override
    public void close() {
        if (!this.closed.compareAndSet(false, true)) {
            return;
        }
        try (TarballRegistry _ = this.registry) {
            for (HarnessRoute route : this.routes) {
                route.remove();
            }
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not remove the route to the local npm registry", exception);
        }
    }
}
