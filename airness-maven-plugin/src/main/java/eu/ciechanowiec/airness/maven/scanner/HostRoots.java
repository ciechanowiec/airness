package eu.ciechanowiec.airness.maven.scanner;

import eu.ciechanowiec.airness.governance.ProcessErrorTail;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Optional;
import lombok.experimental.UtilityClass;

/**
 * The certificate authorities the host trusts, for a container that reaches the network through the host.
 *
 * <p>A network that inspects TLS signs every connection with an authority the host trusts and an image does not,
 * so a container that downloads anything fails to verify the certificate. On macOS the authorities are read from
 * the system keychains with {@code security}. Elsewhere they are the system's certificate bundle, where Linux keeps
 * every authority it trusts, the ones an administrator added included, as the dev container adds those of
 * {@code .devcontainer/extra-ca-certificates}. A host with neither writes an empty file and the image's own roots
 * decide.
 */
@UtilityClass
final class HostRoots {

    /**
     * The certificate bundles of the Linux families, Debian, Ubuntu and Alpine first, then Fedora and Red Hat,
     * openSUSE, and the path Alpine and others also link, of which the first that exists is read.
     */
    private static final List<Path> SYSTEM_BUNDLES = List.of(
        Path.of("/etc/ssl/certs/ca-certificates.crt"), Path.of("/etc/pki/tls/certs/ca-bundle.crt"),
        Path.of("/etc/ssl/ca-bundle.pem"), Path.of("/etc/ssl/cert.pem")
    );

    // Exits cleanly without security, which only macOS has, so a host without a keychain exports nothing.
    private static final String EXPORT = "command -v security >/dev/null 2>&1 || exit 0; "
        + "exec security find-certificate -a -p \"$@\"";

    /**
     * Writes the host's trusted roots as PEM, or an empty file where the host has neither a keychain nor a system
     * certificate bundle to read.
     *
     * @param destination the file to write
     * @throws IOException when the file cannot be written, or the export cannot start or fails, with the reason
     *                     the export gave
     */
    static void write(Path destination) throws IOException {
        write(
            destination, List.of(
                "sh", "-c", EXPORT, "sh", "/System/Library/Keychains/SystemRootCertificates.keychain",
                "/Library/Keychains/System.keychain"
            ), SYSTEM_BUNDLES
        );
    }

    /**
     * Writes what the keychain export prints, or, where it prints nothing, the first of the bundles that exists.
     *
     * @param destination the file to write
     * @param keychain    the command that prints the roots of the host's keychains, and nothing where it has none
     * @param bundles     the system certificate bundles, in the order they are looked for
     * @throws IOException when the file cannot be written, the export cannot start or fails, or the bundle cannot
     *                     be read
     */
    static void write(Path destination, List<String> keychain, List<Path> bundles) throws IOException {
        export(destination, keychain);
        Optional<Path> bundle = bundles.stream().filter(Files::isRegularFile).findFirst();
        if (Files.size(destination) == 0 && bundle.isPresent()) {
            Files.copy(bundle.get(), destination, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /**
     * Writes what the given export command prints, and fails with the reason it gave when it fails.
     *
     * @param destination the file to write
     * @param command     the command that prints the roots
     * @throws IOException when the file cannot be written, or the command cannot start or fails
     */
    static void export(Path destination, List<String> command) throws IOException {
        Files.writeString(destination, "");
        ProcessBuilder export = new ProcessBuilder(command)
            .redirectOutput(ProcessBuilder.Redirect.appendTo(destination.toFile()));
        try (ProcessErrorTail error = ProcessErrorTail.of(export)) {
            int exit = export.start().onExit().join().exitValue();
            if (exit != 0) {
                throw new IOException(
                    "Could not read the host's trusted certificate authorities (exit code " + exit + "): "
                        + error.text()
                );
            }
        }
    }
}
