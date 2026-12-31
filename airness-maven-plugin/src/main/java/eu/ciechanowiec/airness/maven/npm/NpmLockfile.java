package eu.ciechanowiec.airness.maven.npm;

import eu.ciechanowiec.airness.maven.node.project.PnpmLock;
import eu.ciechanowiec.airness.maven.node.project.PnpmLock.Dependency;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import lombok.SneakyThrows;

/**
 * The {@code pnpm-lock.yaml} of a node project, read for what a build that installs no node project still knows: which
 * lockfile stands there, and whether the product ships any package it resolves.
 *
 * @param file the lockfile, which can be absent
 */
record NpmLockfile(Path file) {

    private static final String DEVELOPMENT = "devDependencies";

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
        try {
            Map<String, Map<String, Dependency>> importers = Files.isRegularFile(this.file)
                ? PnpmLock.read(this.file).importers() : Map.of();
            return importers.isEmpty() || importers.values().stream().flatMap(members -> members.values().stream())
                .anyMatch(dependency -> !DEVELOPMENT.equals(dependency.kind()));
        } catch (IOException _) {
            return true;
        }
    }
}
