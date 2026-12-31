package eu.ciechanowiec.airness.maven.node.registry;

import eu.ciechanowiec.airness.maven.node.project.PackageManifests;
import eu.ciechanowiec.airness.maven.node.project.PnpmLock;
import eu.ciechanowiec.airness.maven.node.project.PnpmLock.Dependency;
import eu.ciechanowiec.airness.maven.node.project.WorkspaceOverrides;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The lockfile of a node project beside the harness packages a registry serves it.
 *
 * <p>A frozen install refuses a lockfile that records another integrity for a served package than its tarball has, as
 * after every change to the harness under one SNAPSHOT version, and one whose importers disagree with their
 * {@code package.json}, as after a dependency is added, removed, given another version or moved to another kind.
 *
 * @param project the node project's directory, which holds the lockfile
 * @param served  the harness packages the registry serves
 */
public record HarnessLock(Path project, List<PackedPackage> served) {

    private static final List<String> PRECEDENCE = List.of(
        "optionalDependencies", "dependencies", "devDependencies"
    );
    private static final String IMPORTER = " in importer ";
    private static final String ASKS = ": its package.json asks for ";

    public HarnessLock {
        served = List.copyOf(served);
    }

    /**
     * The lockfile.
     *
     * @return the file, which need not exist
     */
    public Path file() {
        return this.project.resolve(PnpmLock.NAME);
    }

    /**
     * Why a frozen install would refuse the lockfile.
     *
     * @return what is wrong with it, a line each, or nothing when it is current
     * @throws IOException when the lockfile or a {@code package.json} cannot be read
     */
    public List<String> problems() throws IOException {
        if (!Files.isRegularFile(this.file())) {
            return List.of("the lockfile " + this.file() + " does not exist yet");
        }
        return this.conflicted() ? List.of("the lockfile " + this.file() + " holds merge conflict markers")
            : this.stale();
    }

    private List<String> stale() throws IOException {
        List<String> stale = this.entries(PnpmLock.read(this.file()));
        String heading = "the lockfile " + this.file() + " is stale, so a frozen install would refuse it:";
        return stale.isEmpty() ? List.of()
            : Stream.concat(Stream.of(heading), stale.stream().map(entry -> "  " + entry)).toList();
    }

    private boolean conflicted() throws IOException {
        try (Stream<String> lines = Files.lines(this.file())) {
            return lines.anyMatch(line -> line.startsWith("<<<<<<< ") || line.startsWith(">>>>>>> "));
        }
    }

    private List<String> entries(PnpmLock lock) {
        // pnpm may record a dependency an override replaces under the specifier of the override, and what is wrong
        // with a served package is said by its integrity and version, so the specifier of neither proves a drift.
        Set<String> unproven = Stream.concat(
            WorkspaceOverrides.names(this.project).stream(), this.served.stream().map(PackedPackage::name)
        ).collect(Collectors.toUnmodifiableSet());
        Stream<String> integrities = this.served.stream().flatMap(each -> integrity(lock, each).stream());
        Stream<String> dependencies = lock.importers().entrySet().stream().sorted(Map.Entry.comparingByKey()).flatMap(
            importer -> declared(lock, this.project.resolve(importer.getKey())).stream().flatMap(
                declared -> {
                    Importer compared = new Importer(importer.getKey(), declared, importer.getValue());
                    return Stream.concat(
                        this.served.stream().flatMap(each -> compared.version(each).stream()), compared.drifts(unproven)
                    );
                }
            )
        );
        return Stream.concat(integrities, dependencies).toList();
    }

    private static Optional<String> integrity(PnpmLock lock, PackedPackage served) {
        String coordinate = served.name() + '@' + served.version();
        return Optional.ofNullable(lock.integrities().get(coordinate))
            .filter(recorded -> !recorded.equals(served.integrity())).map(
                recorded -> coordinate + ": the lockfile records " + recorded + ", but " + served.file() + " has "
                    + served.integrity()
            );
    }

    // What the package.json of an importer names, or nothing where the lockfile outlived it. Of one name in several
    // sections pnpm records the optional one, then the one the product runs with, then a development one, and a peer
    // only where no section names it.
    private static Optional<Map<String, Dependency>> declared(PnpmLock lock, Path importer) {
        return PackageManifests.text(importer).map(
            manifest -> Stream.concat(
                PackageManifests.installed(manifest)
                    .sorted(Comparator.comparingInt(declaration -> PRECEDENCE.indexOf(declaration.section()))),
                lock.installsPeers() ? PackageManifests.peers(manifest) : Stream.empty()
            ).collect(
                Collectors.toUnmodifiableMap(
                    PackageManifests.Declaration::name,
                    declaration -> new Dependency(declaration.section(), declaration.specifier()), (first, _) -> first
                )
            )
        );
    }

    /**
     * One importer, as its {@code package.json} and the lockfile describe it.
     *
     * @param path     its path relative to the lockfile
     * @param declared the dependencies its {@code package.json} names
     * @param recorded the dependencies the lockfile records
     */
    private record Importer(String path, Map<String, Dependency> declared, Map<String, Dependency> recorded) {

        // A lockfile written before the harness version was raised, which no frozen install accepts.
        Optional<String> version(PackedPackage served) {
            boolean asked = this.specifier(this.declared, served.name()).filter(served.version()::equals).isPresent();
            Optional<String> held = this.specifier(this.recorded, served.name());
            return asked && held.filter(served.version()::equals).isEmpty()
                ? Optional.of(
                    served.name() + IMPORTER + this.path + ASKS + served.version() + ", which " + served.file()
                        + " serves, but the lockfile records " + held.map(found -> "specifier " + found)
                            .orElse("no specifier")
                )
                : Optional.empty();
        }

        private Optional<String> specifier(Map<String, Dependency> dependencies, String name) {
            return Optional.ofNullable(dependencies.get(name)).map(Dependency::specifier);
        }

        Stream<String> drifts(Set<String> unproven) {
            return Stream.concat(this.declared.keySet().stream(), this.recorded.keySet().stream()).distinct().sorted()
                .flatMap(
                    name -> this.moved(name)
                        .or(() -> unproven.contains(name) ? Optional.empty() : this.respecified(name)).stream()
                );
        }

        private Optional<String> moved(String name) {
            return Optional.ofNullable(this.declared.get(name)).flatMap(
                named -> Optional.ofNullable(this.recorded.get(name)).filter(held -> !held.kind().equals(named.kind()))
                    .map(
                        held -> name + IMPORTER + this.path + ": its package.json names it under " + named.kind()
                            + ", but the lockfile records it under " + held.kind()
                    )
            );
        }

        private Optional<String> respecified(String name) {
            Optional<String> asked = this.specifier(this.declared, name);
            Optional<String> held = this.specifier(this.recorded, name);
            if (asked.equals(held)) {
                return Optional.empty();
            }
            String place = name + IMPORTER + this.path;
            return Optional.of(
                asked.map(
                    wanted -> place + ASKS + wanted + ", but the lockfile records "
                        + held.map(found -> "specifier " + found).orElse("no specifier")
                ).orElseGet(
                    () -> place + ": the lockfile records specifier " + held.orElseThrow()
                        + ", but its package.json no longer names it"
                )
            );
        }
    }
}
