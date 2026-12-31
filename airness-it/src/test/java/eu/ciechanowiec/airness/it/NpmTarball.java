package eu.ciechanowiec.airness.it;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.UnaryOperator;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;

/**
 * The tarballs a case makes for a registry to serve, each holding its files under {@code package} as npm packs them.
 */
@UtilityClass
public final class NpmTarball {

    private static final String ROOT = "package";
    private static final String TAR = "tar";

    /**
     * Packs a directory that holds a {@code package} directory.
     *
     * @param staging the directory
     * @param target  the tarball to write
     */
    @SneakyThrows
    static void pack(Path staging, Path target) {
        Execution.require(
            "tarball_pack_" + target.getFileName(), staging,
            List.of(TAR, "-czf", target.toString(), "-C", staging.toString(), ROOT)
        );
    }

    /**
     * Packs a copy of a tarball whose {@code package.json} is changed, such as the same package under another name or
     * version.
     *
     * @param source the tarball to copy
     * @param target the tarball to write
     * @param change what becomes of the {@code package.json}
     */
    @SneakyThrows
    public static void repack(Path source, Path target, UnaryOperator<ObjectNode> change) {
        Path staging = Files.createTempDirectory(Harness.scratch(), ".tarball-");
        Execution.require(
            "tarball_unpack_" + target.getFileName(), staging,
            List.of(TAR, "-xzf", source.toString(), "-C", staging.toString())
        );
        Path manifest = staging.resolve(ROOT).resolve("package.json");
        ObjectNode changed = change.apply(JsonText.object(Files.readString(manifest)));
        Files.writeString(manifest, JsonText.printed(changed));
        pack(staging, target);
    }
}
