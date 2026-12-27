package eu.ciechanowiec.airness.maven.shipped;

import eu.ciechanowiec.airness.governance.ModuleOutput;
import eu.ciechanowiec.airness.governance.content.ProvenanceCheck;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;
import org.apache.maven.project.MavenProject;

/**
 * The third-party files a module's compiled output packs into its archive.
 *
 * <p>A committed file is packed where the output holds its bytes, whatever name a bundler gave the copy, and a test
 * fixture that only shares a name with a resource is not taken for it. A downloaded file is known by its name alone,
 * since the repository does not hold its bytes.
 */
@UtilityClass
public final class PackedFiles {

    /**
     * Finds the declared files a module packs.
     *
     * @param module the module
     * @param output the module's compiled output, which its archive packs whole
     * @return each packed file's declaration, by its path in the output with forward slashes
     */
    public static Map<String, DeclaredFile> in(MavenProject module, Path output) {
        List<DeclaredFile> declared = DeclaredFiles.of(module);
        Map<String, DeclaredFile> packed = new TreeMap<>();
        ModuleOutput.files(output, "").forEach(
            file -> declared.stream().filter(each -> packs(each, file)).min(preference(file))
                .ifPresent(each -> packed.put(output.relativize(file).toString().replace('\\', '/'), each))
        );
        return packed;
    }

    // Two declared files can hold the same bytes. The one whose declaration lies beside the copy already is the one the
    // copy came from, and otherwise the one of the same name.
    private static Comparator<DeclaredFile> preference(Path file) {
        String beside = beside(file);
        return Comparator.comparing((DeclaredFile each) -> !each.declaration().text().equals(beside))
            .thenComparing(each -> !each.fileName().equals(String.valueOf(file.getFileName())));
    }

    @SneakyThrows
    private static String beside(Path file) {
        Path sidecar = file.resolveSibling(file.getFileName() + ProvenanceCheck.SIDECAR);
        return Files.isRegularFile(sidecar) ? Files.readString(sidecar) : "";
    }

    @SneakyThrows
    private static boolean packs(DeclaredFile declared, Path file) {
        return switch (declared.origin()) {
            case COMMITTED -> Files.size(file) > 0 && Files.mismatch(declared.source(), file) < 0;
            case DOWNLOADED -> declared.fileName().equals(String.valueOf(file.getFileName()));
            case EMBEDDED -> false;
        };
    }
}
