package eu.ciechanowiec.airness.maven.node.project;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.error.YAMLException;

/**
 * What a {@code pnpm-lock.yaml} records that a frozen install compares: the dependencies of each importer and the
 * integrity of each package.
 *
 * @param importers     the dependencies of each importer, by its path relative to the lockfile and then by name
 * @param integrities   the integrity of each package, by {@code <name>@<version>}
 * @param installsPeers whether pnpm installs and records the peers no other section of a {@code package.json} names
 */
public record PnpmLock(
    Map<String, Map<String, Dependency>> importers, Map<String, String> integrities, boolean installsPeers
) {

    /**
     * The lockfile's name.
     */
    public static final String NAME = "pnpm-lock.yaml";
    private static final String IMPORTERS = "importers";

    public PnpmLock {
        importers = Map.copyOf(importers);
        integrities = Map.copyOf(integrities);
    }

    /**
     * Reads a lockfile. It can hold a document of its own for the package manager before the project's, which is the
     * last one.
     *
     * @param lockfile the lockfile
     * @return what it records
     * @throws IOException when it cannot be read or is no YAML
     */
    public static PnpmLock read(Path lockfile) throws IOException {
        LoaderOptions options = new LoaderOptions();
        // The lockfile of a large workspace is longer than the parser's default limit.
        options.setCodePointLimit(Integer.MAX_VALUE);
        try {
            Map<?, ?> project = StreamSupport.stream(
                new Yaml(new SafeConstructor(options)).loadAll(Files.readString(lockfile)).spliterator(), false
            ).map(PnpmWorkspace::mapping).filter(document -> document.containsKey(IMPORTERS))
                .reduce((_, last) -> last).orElseGet(Map::of);
            Object peers = PnpmWorkspace.mapping(project.get("settings")).get("autoInstallPeers");
            return new PnpmLock(importers(project), integrities(project), Boolean.TRUE.equals(peers));
        } catch (YAMLException exception) {
            throw new IOException(lockfile + " is not valid YAML, so what it locks cannot be read", exception);
        }
    }

    private static Map<String, Map<String, Dependency>> importers(Map<?, ?> project) {
        Map<String, Map<String, Dependency>> importers = new LinkedHashMap<>();
        PnpmWorkspace.mapping(project.get(IMPORTERS)).forEach(
            (importer, sections) -> importers.put(
                String.valueOf(importer), dependencies(PnpmWorkspace.mapping(sections))
            )
        );
        return importers;
    }

    private static Map<String, Dependency> dependencies(Map<?, ?> sections) {
        Map<String, Dependency> dependencies = new LinkedHashMap<>();
        PackageManifests.INSTALLED.forEach(
            kind -> PnpmWorkspace.mapping(sections.get(kind))
                .forEach((name, entry) -> dependencies.put(String.valueOf(name), dependency(kind, entry)))
        );
        return dependencies;
    }

    private static Dependency dependency(String kind, Object entry) {
        return new Dependency(kind, String.valueOf(PnpmWorkspace.mapping(entry).get("specifier")));
    }

    private static Map<String, String> integrities(Map<?, ?> project) {
        return PnpmWorkspace.mapping(project.get("packages")).entrySet().stream().flatMap(
            entry -> integrity(entry.getValue()).map(found -> Map.entry(String.valueOf(entry.getKey()), found)).stream()
        ).collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    private static Optional<String> integrity(Object resolved) {
        Map<?, ?> resolution = PnpmWorkspace.mapping(PnpmWorkspace.mapping(resolved).get("resolution"));
        return Optional.ofNullable(resolution.get("integrity")).map(String::valueOf);
    }

    /**
     * A dependency, as a {@code package.json} names it and a lockfile records it.
     *
     * @param kind      the section that holds it
     * @param specifier what it asks for
     */
    public record Dependency(String kind, String specifier) {
    }
}
