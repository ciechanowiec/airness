package eu.ciechanowiec.airness.maven.node.registry;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.zip.GZIPInputStream;
import lombok.SneakyThrows;

/**
 * An npm package as its tarball packs it, read whole from the file.
 */
public final class PackedPackage {

    private static final String MANIFEST = "package/package.json";
    // A tar archive is a sequence of blocks: a header, then the entry's content, filled up to a whole block. The header
    // states the entry's name in its first field and the size of the content in octal digits.
    private static final int BLOCK = 512;
    private static final int NAME_LENGTH = 100;
    private static final int SIZE_START = 124;
    private static final int SIZE_LENGTH = 12;
    private static final int OCTAL = 8;

    private final Path file;
    private final byte[] content;
    private final ObjectNode manifest;

    private PackedPackage(Path file, byte[] content, ObjectNode manifest) {
        this.file = file;
        this.content = content;
        this.manifest = manifest;
    }

    /**
     * Reads a tarball.
     *
     * @param tarball the tarball
     * @return the package
     * @throws IOException when the file cannot be read or packs no {@code package.json}
     */
    public static PackedPackage read(Path tarball) throws IOException {
        byte[] content = Files.readAllBytes(tarball);
        try (InputStream entries = new GZIPInputStream(new ByteArrayInputStream(content))) {
            ObjectNode manifest = new ObjectMapper().readValue(packedManifest(entries, tarball), ObjectNode.class);
            return new PackedPackage(tarball, content, manifest);
        }
    }

    /**
     * Reads several tarballs.
     *
     * @param tarballs the tarballs
     * @return the packages, in the same order
     * @throws IOException when a file cannot be read or packs no {@code package.json}
     */
    public static List<PackedPackage> all(Iterable<Path> tarballs) throws IOException {
        List<PackedPackage> packages = new ArrayList<>();
        for (Path tarball : tarballs) {
            packages.add(read(tarball));
        }
        return List.copyOf(packages);
    }

    private static byte[] packedManifest(InputStream entries, Path tarball) throws IOException {
        for (byte[] header = entries.readNBytes(BLOCK); named(header); header = entries.readNBytes(BLOCK)) {
            int size = Integer.parseInt(field(header, SIZE_START, SIZE_LENGTH), OCTAL);
            if (MANIFEST.equals(field(header, 0, NAME_LENGTH))) {
                return entries.readNBytes(size);
            }
            entries.skipNBytes(Math.ceilDiv(size, BLOCK) * (long) BLOCK);
        }
        throw new IOException(tarball + " packs no " + MANIFEST);
    }

    // The archive ends with blocks of zeros, which name no entry.
    private static boolean named(byte[] header) {
        return header.length == BLOCK && header[0] != 0;
    }

    private static String field(byte[] header, int start, int length) {
        String padded = new String(header, start, length, StandardCharsets.UTF_8);
        int end = padded.indexOf('\0');
        return (end < 0 ? padded : padded.substring(0, end)).strip();
    }

    /**
     * The package's name.
     *
     * @return the name, such as {@code @airness/node}
     */
    String name() {
        return this.manifest.path("name").asText();
    }

    /**
     * The package's version.
     *
     * @return the version
     */
    String version() {
        return this.manifest.path("version").asText();
    }

    /**
     * The tarball it was read from.
     *
     * @return the file
     */
    Path file() {
        return this.file;
    }

    /**
     * Its {@code package.json}.
     *
     * @return a copy of the document
     */
    ObjectNode manifest() {
        return this.manifest.deepCopy();
    }

    /**
     * The bytes of the tarball.
     *
     * @return a copy of the bytes
     */
    byte[] content() {
        return this.content.clone();
    }

    /**
     * What a lockfile records of the tarball.
     *
     * @return its SHA-512, as npm writes an integrity
     */
    @SneakyThrows
    String integrity() {
        return "sha512-" + Base64.getEncoder().encodeToString(
            MessageDigest.getInstance("SHA-512").digest(this.content)
        );
    }
}
