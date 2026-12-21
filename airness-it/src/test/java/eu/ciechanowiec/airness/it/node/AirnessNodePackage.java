package eu.ciechanowiec.airness.it.node;

import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.Harness;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;

/**
 * The {@code @airness/node} tarball this build packed and installed, and what a lockfile records of it.
 */
@UtilityClass
final class AirnessNodePackage {

    private static final Pattern LOCKED_INTEGRITY = Pattern.compile(
        "'@airness/node@[^']+':\\s*\\n\\s*resolution: \\{integrity: ([^,}\\s]+)"
    );

    /**
     * The tarball the reactor packed under {@code airness-node/target}.
     *
     * @return its path
     */
    static Path packed() {
        return Harness.repository().resolve("airness-node/target/airness-node-" + Harness.version() + ".tgz");
    }

    /**
     * The tarball the reactor packed a second time, from an emptied dist, under {@code airness-node/target/repack}.
     *
     * @return its path
     */
    static Path repacked() {
        return Harness.repository().resolve("airness-node/target/repack/airness-node-" + Harness.version() + ".tgz");
    }

    /**
     * The tarball {@code mvn install} attached to the artifact of airness-node in the local repository.
     *
     * @return its path
     */
    static Path installed() {
        return Harness.localRepository().resolve(
            "eu/ciechanowiec/airness-node/" + Harness.version() + "/airness-node-" + Harness.version() + ".tgz"
        );
    }

    /**
     * The entries of a tarball, as {@code tar -tzf} lists them.
     *
     * @param id      the name the listing's log is written under, unique within the run
     * @param tarball the tarball
     * @return its entries, or nothing when it cannot be listed
     */
    static Optional<List<String>> entries(String id, Path tarball) {
        Execution listed = Execution.run(id, Harness.scratch(), Map.of(), List.of("tar", "-tzf", tarball.toString()));
        return listed.status() == 0 ? Optional.of(listed.lines()) : Optional.empty();
    }

    /**
     * Whether a lockfile records, for {@code @airness/node}, the integrity of a tarball, compared as the sha512 text
     * exactly, as pnpm compares it, never as the content behind it.
     *
     * @param tarball  the tarball
     * @param lockfile the lockfile
     * @return whether the lockfile exists and records that integrity
     */
    @SneakyThrows
    static boolean locksIntegrityOf(Path tarball, Path lockfile) {
        if (!Files.isRegularFile(tarball) || !Files.isRegularFile(lockfile)) {
            return false;
        }
        String packed = "sha512-" + Base64.getEncoder().encodeToString(
            MessageDigest.getInstance("SHA-512").digest(Files.readAllBytes(tarball))
        );
        Matcher locked = LOCKED_INTEGRITY.matcher(Files.readString(lockfile));
        return locked.find() && locked.group(1).equals(packed);
    }
}
