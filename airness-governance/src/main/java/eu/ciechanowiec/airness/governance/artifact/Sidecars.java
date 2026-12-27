package eu.ciechanowiec.airness.governance.artifact;

import eu.ciechanowiec.airness.governance.content.ProvenanceCheck;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.jar.JarFile;
import java.util.zip.ZipEntry;
import lombok.experimental.UtilityClass;

/**
 * The provenance declarations an archive carries beside the files they declare.
 *
 * <p>A file that is someone else's work travels with the sidecar {@code <file>.license}, so an archive says itself
 * which of its files are third-party ones and under which license, whichever module or repository built it.
 */
@UtilityClass
public final class Sidecars {

    /**
     * Reads the complete declarations of an archive whose declared file lies beside them.
     *
     * @param archive the archive
     * @return each declaration, by the entry name of the file it declares
     * @throws UncheckedIOException when the archive cannot be read
     */
    public static Map<String, ProvenanceCheck.Declaration> of(Path archive) {
        try (JarFile jar = new JarFile(archive.toFile())) {
            Map<String, ProvenanceCheck.Declaration> declared = new TreeMap<>();
            for (ZipEntry entry : jar.stream().filter(entry -> sidecar(jar, entry)).toList()) {
                String file = declared(entry);
                ProvenanceCheck.declaration(Path.of(file), text(jar, entry))
                    .ifPresent(declaration -> declared.put(file, declaration));
            }
            return declared;
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not read the declarations in " + archive, exception);
        }
    }

    private static boolean sidecar(JarFile jar, ZipEntry entry) {
        return entry.getName().endsWith(ProvenanceCheck.SIDECAR)
            && Optional.ofNullable(jar.getEntry(declared(entry))).isPresent();
    }

    private static String declared(ZipEntry sidecar) {
        String name = sidecar.getName();
        return name.substring(0, name.length() - ProvenanceCheck.SIDECAR.length());
    }

    /**
     * Reads an entry of an open archive as UTF-8 text.
     *
     * @param jar   the archive
     * @param entry the entry
     * @return its text
     * @throws IOException when the entry cannot be read
     */
    static String text(JarFile jar, ZipEntry entry) throws IOException {
        try (InputStream input = jar.getInputStream(entry)) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
