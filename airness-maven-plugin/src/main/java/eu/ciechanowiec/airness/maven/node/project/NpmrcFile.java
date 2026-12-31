package eu.ciechanowiec.airness.maven.node.project;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Objects;
import lombok.experimental.UtilityClass;

/**
 * Writes an {@code .npmrc}, whose lines may hold a registry token.
 */
@UtilityClass
public final class NpmrcFile {

    /**
     * Writes the file, or deletes it when the lines hold nothing but blanks. The file is replaced in one step, so pnpm
     * never reads it half written. The lines go to a file beside it that only its owner can read, which takes the
     * permissions of the file it replaces once it holds them all, and which goes when the write fails.
     *
     * @param npmrc the file, which need not exist
     * @param lines its lines
     * @throws IOException when the file cannot be written
     */
    public static void write(Path npmrc, List<String> lines) throws IOException {
        if (lines.stream().allMatch(String::isBlank)) {
            Files.deleteIfExists(npmrc);
        } else {
            replace(npmrc, lines);
        }
    }

    private static void replace(Path npmrc, List<String> lines) throws IOException {
        Path directory = Objects.requireNonNull(npmrc.toAbsolutePath().getParent(), "a file lives in a directory");
        Path partial = Files.createTempFile(directory, ".npmrc.", ".partial");
        try {
            Files.write(partial, lines);
            if (Files.exists(npmrc)) {
                Files.setPosixFilePermissions(partial, Files.getPosixFilePermissions(npmrc));
            }
            Files.move(partial, npmrc, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(partial);
        }
    }
}
