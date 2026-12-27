package eu.ciechanowiec.airness.governance.artifact;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.jar.JarFile;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;

/**
 * The SHA-256 of a file or an archive entry, read as a stream, so a model of any size is never held in memory.
 */
@UtilityClass
public final class FileDigest {

    /**
     * Digests everything a stream holds.
     *
     * @param content the stream, which the caller closes
     * @return the digest, in lower-case hexadecimal
     */
    @SneakyThrows
    static String of(InputStream content) {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        new DigestInputStream(content, digest).transferTo(OutputStream.nullOutputStream());
        return HexFormat.of().formatHex(digest.digest());
    }

    /**
     * Digests a file.
     *
     * @param file the file
     * @return the digest, in lower-case hexadecimal
     */
    @SneakyThrows
    public static String of(Path file) {
        try (InputStream content = Files.newInputStream(file)) {
            return of(content);
        }
    }

    /**
     * Digests an entry of an archive.
     *
     * @param archive the archive
     * @param entry   the entry's name, which the archive holds
     * @return the digest, in lower-case hexadecimal
     */
    @SneakyThrows
    public static String of(Path archive, String entry) {
        try (
            JarFile jar = new JarFile(archive.toFile());
            InputStream content = jar.getInputStream(jar.getEntry(entry))
        ) {
            return of(content);
        }
    }
}
