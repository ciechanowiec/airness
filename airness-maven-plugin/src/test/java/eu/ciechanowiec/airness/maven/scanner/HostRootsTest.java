package eu.ciechanowiec.airness.maven.scanner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class HostRootsTest {

    private static final String BEGIN = "-----BEGIN CERTIFICATE-----";
    private static final String END = "-----END CERTIFICATE-----";

    @Test
    @SneakyThrows
    void replacesTheFileWithTheHostRootsWhereAKeychainExists(@TempDir Path directory) {
        Path roots = directory.resolve("host.pem");
        Files.writeString(roots, "stale content from an earlier run\n");

        HostRoots.write(roots);

        String written = Files.readString(roots).strip();
        boolean keychain = System.getProperty("os.name").startsWith("Mac");
        assertEquals(keychain, !written.isEmpty(), "only macOS has system keychains to export");
        boolean empty = written.isEmpty();
        boolean pem = written.startsWith(BEGIN) && written.endsWith(END);
        assertTrue(empty || pem, "nothing but PEM roots");
    }

    @Test
    void namesTheReasonAFailedExportGave(@TempDir Path directory) {
        Path roots = directory.resolve("host.pem");

        IOException failure = assertThrows(
            IOException.class, () -> HostRoots.export(roots, List.of("sh", "-c", "echo locked >&2; exit 2"))
        );

        assertEquals(
            "Could not read the host's trusted certificate authorities (exit code 2): locked", failure.getMessage()
        );
    }
}
