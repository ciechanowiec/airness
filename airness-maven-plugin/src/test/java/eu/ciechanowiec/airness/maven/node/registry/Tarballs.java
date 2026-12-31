package eu.ciechanowiec.airness.maven.node.registry;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.GZIPOutputStream;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;

/**
 * Packs the tarballs the registry tests serve, with a file before the manifest that fills no whole block.
 */
@UtilityClass
final class Tarballs {

    @SneakyThrows
    static Path packed(Path file, String name, String version, String source) {
        Map<String, String> entries = new LinkedHashMap<>();
        entries.put("package/index.js", source);
        entries.put(
            "package/package.json", new ObjectMapper().writeValueAsString(Map.of("name", name, "version", version))
        );
        return archive(file, entries);
    }

    @SneakyThrows
    static Path withoutManifest(Path file) {
        return archive(file, Map.of("package/index.js", "export {}\n"));
    }

    @SneakyThrows
    private static Path archive(Path file, Map<String, String> entries) {
        try (
            OutputStream output = Files.newOutputStream(file);
            TarArchiveOutputStream archive = new TarArchiveOutputStream(new GZIPOutputStream(output))
        ) {
            for (Map.Entry<String, String> each : entries.entrySet()) {
                add(archive, each.getKey(), each.getValue().getBytes(StandardCharsets.UTF_8));
            }
        }
        return file;
    }

    @SneakyThrows
    private static void add(TarArchiveOutputStream archive, String name, byte[] content) {
        TarArchiveEntry entry = new TarArchiveEntry(name);
        entry.setSize(content.length);
        // One content always packs to the same bytes, and so to the same integrity.
        entry.setModTime(0);
        archive.putArchiveEntry(entry);
        archive.write(content);
        archive.closeArchiveEntry();
    }
}
