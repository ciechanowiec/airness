package eu.ciechanowiec.airness.governance.artifact;

import eu.ciechanowiec.airness.governance.Findings;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.jar.JarFile;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;

/**
 * An executable archive nests only the libraries its application runs with.
 *
 * <p>Spring Boot nests a dependency of provided scope too, because a servlet container might not supply it, so a
 * compiler plugin or an annotation library a module needs only to compile ships with the product. Neither the notices
 * nor the SBOM names it, since both describe what the application runs with. A nested archive is therefore one of the
 * module's compile or runtime dependencies, byte for byte, or the JAR mode tools the Spring Boot plugin adds, and the
 * SBOM marks none of them as left out.
 */
public final class NestedLibraries {

    private static final String LIBRARIES = "BOOT-INF/lib/";
    private static final String TOOLS = LIBRARIES + "spring-boot-jarmode-tools-";

    private final Path artifact;
    private final Collection<Path> resolved;
    private final Set<String> excluded;

    /**
     * Creates the reading of one finished archive's nested libraries.
     *
     * @param artifact the JAR to inspect
     * @param resolved the archives of the module's compile and runtime dependencies
     * @param excluded the file names of the components the module's SBOM marks as left out of the archive
     */
    public NestedLibraries(Path artifact, Collection<Path> resolved, Collection<String> excluded) {
        this.artifact = artifact;
        this.resolved = List.copyOf(resolved);
        this.excluded = Set.copyOf(excluded);
    }

    /**
     * Both rules, with one offence per nested archive.
     *
     * @return the verdicts, clean for an archive that nests nothing under {@code BOOT-INF/lib}
     */
    public List<Findings> findings() {
        Map<String, String> nested = this.nested();
        Set<String> runtime = nested.isEmpty() ? Set.of()
            : this.resolved.stream().map(FileDigest::of).collect(Collectors.toUnmodifiableSet());
        return List.of(
            new Findings(
                "Nested libraries that are no compile or runtime dependency (declare one the application runs without"
                    + " as <optional>true</optional>, which the Spring Boot plugin leaves out)",
                nested.entrySet().stream().filter(entry -> !entry.getKey().startsWith(TOOLS))
                    .filter(entry -> !runtime.contains(entry.getValue())).map(Map.Entry::getKey).toList()
            ),
            new Findings(
                "Nested libraries the SBOM marks as left out of the archive",
                nested.keySet().stream().filter(name -> this.excluded.contains(name.substring(LIBRARIES.length())))
                    .toList()
            )
        );
    }

    // The digest of each nested library, by its entry name.
    private Map<String, String> nested() {
        try (JarFile jar = new JarFile(this.artifact.toFile())) {
            Map<String, String> nested = new TreeMap<>();
            for (ZipEntry entry : jar.stream().filter(NestedLibraries::library).toList()) {
                nested.put(entry.getName(), digest(jar, entry));
            }
            return nested;
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not inspect artifact " + this.artifact, exception);
        }
    }

    private static boolean library(ZipEntry entry) {
        return !entry.isDirectory() && entry.getName().startsWith(LIBRARIES);
    }

    private static String digest(JarFile jar, ZipEntry entry) throws IOException {
        try (InputStream input = jar.getInputStream(entry)) {
            return FileDigest.of(input);
        }
    }
}
