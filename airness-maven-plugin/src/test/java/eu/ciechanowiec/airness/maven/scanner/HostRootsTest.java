package eu.ciechanowiec.airness.maven.scanner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class HostRootsTest {

    private static final String BEGIN = "-----BEGIN CERTIFICATE-----";
    private static final String END = "-----END CERTIFICATE-----";
    private static final List<String> NO_KEYCHAIN = List.of("sh", "-c", "exit 0");
    private static final String SYSTEM_ROOT = BEGIN + "\nsystem\n" + END + "\n";

    @Test
    @SneakyThrows
    void replacesTheFileWithTheHostRootsWhereAKeychainOrASystemBundleExists(@TempDir Path directory) {
        Path roots = directory.resolve("host.pem");
        Files.writeString(roots, "stale content from an earlier run\n");

        HostRoots.write(roots);

        String written = Files.readString(roots).strip();
        boolean keychain = System.getProperty("os.name").startsWith("Mac");
        boolean bundle = Stream.of(
            "/etc/ssl/certs/ca-certificates.crt", "/etc/pki/tls/certs/ca-bundle.crt", "/etc/ssl/ca-bundle.pem",
            "/etc/ssl/cert.pem"
        ).map(Path::of).anyMatch(Files::isRegularFile);
        assertEquals(keychain || bundle, !written.isEmpty(), "a host exports its keychain or its system bundle");
        boolean empty = written.isEmpty();
        boolean pem = written.startsWith(BEGIN) && written.endsWith(END);
        assertTrue(empty || pem, "nothing but PEM roots");
    }

    @Test
    @SneakyThrows
    void copiesTheFirstSystemBundleThatExistsWhereNoKeychainPrintsRoots(@TempDir Path directory) {
        Path roots = directory.resolve("host.pem");
        Path present = Files.writeString(directory.resolve("present.crt"), SYSTEM_ROOT);
        Path later = Files.writeString(directory.resolve("later.crt"), BEGIN + "\nlater\n" + END + "\n");

        HostRoots.write(roots, NO_KEYCHAIN, List.of(directory.resolve("missing.crt"), present, later));

        assertEquals(SYSTEM_ROOT, Files.readString(roots), "the first bundle that exists, as it is");
    }

    @Test
    @SneakyThrows
    void keepsTheKeychainRootsOverASystemBundle(@TempDir Path directory) {
        Path roots = directory.resolve("host.pem");
        Path bundle = Files.writeString(directory.resolve("bundle.crt"), SYSTEM_ROOT);
        String keychainRoot = BEGIN + "\nkeychain\n" + END;

        HostRoots.write(roots, List.of("sh", "-c", "echo \"$1\"", "sh", keychainRoot), List.of(bundle));

        assertEquals(keychainRoot + "\n", Files.readString(roots), "the keychain decides where it has roots");
    }

    @Test
    @SneakyThrows
    void writesAnEmptyFileWhereNeitherAKeychainNorABundleExists(@TempDir Path directory) {
        Path roots = directory.resolve("host.pem");
        Files.writeString(roots, "stale content from an earlier run\n");

        HostRoots.write(roots, NO_KEYCHAIN, List.of(directory.resolve("missing.crt")));

        assertEquals("", Files.readString(roots), "the image's own roots decide");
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
