package eu.ciechanowiec.airness.maven.npm;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;
import lombok.SneakyThrows;
import org.jspecify.annotations.Nullable;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.error.YAMLException;

/**
 * The {@code pnpm-lock.yaml} of a node project, read for what a build that installs no node project still knows: which
 * lockfile stands there, and whether the product ships any package it resolves.
 *
 * @param file the lockfile, which can be absent
 */
record NpmLockfile(Path file) {

    static final String NAME = "pnpm-lock.yaml";

    /**
     * The SHA-256 of the lockfile, and of no text when there is none, as the inventory gate takes it.
     *
     * @return the digest, in lower-case hexadecimal
     */
    @SneakyThrows
    String digest() {
        byte[] text = Files.isRegularFile(this.file) ? Files.readAllBytes(this.file) : new byte[0];
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text));
    }

    /**
     * Whether a member of the project declares a dependency its product runs with. A project whose packages are all
     * development dependencies, such as one that only compiles a page's script, ships none of them.
     *
     * @return whether the product ships an npm package, which a lockfile that cannot be read never denies
     */
    boolean ships() {
        return !Files.isRegularFile(this.file) || !this.developing();
    }

    // A lockfile can hold a document of its own for the package manager before the project's.
    @SneakyThrows
    private boolean developing() {
        String text = Files.readString(this.file);
        try {
            Iterable<Object> documents = new Yaml(new SafeConstructor(new LoaderOptions())).loadAll(text);
            return StreamSupport.stream(documents.spliterator(), false).allMatch(NpmLockfile::development);
        } catch (YAMLException _) {
            return false;
        }
    }

    private static boolean development(Object document) {
        Optional<Map<?, ?>> importers = mapping(document).flatMap(top -> mapping(top.get("importers")));
        Stream<Map<?, ?>> members = importers.stream().flatMap(found -> found.values().stream())
            .flatMap(importer -> mapping(importer).stream());
        return importers.isPresent() && members.noneMatch(
            importer -> importer.containsKey("dependencies") || importer.containsKey("optionalDependencies")
        );
    }

    private static Optional<Map<?, ?>> mapping(@Nullable Object value) {
        return value instanceof Map<?, ?> found ? Optional.of(found) : Optional.empty();
    }
}
