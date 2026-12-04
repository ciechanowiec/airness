package eu.ciechanowiec.airness.maven.scanner;

import eu.ciechanowiec.airness.governance.ProcessErrorTail;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import lombok.experimental.UtilityClass;

/**
 * The certificate authorities the host trusts, for a container that reaches the network through the host.
 *
 * <p>A network that inspects TLS signs every connection with an authority the host trusts and an image does not,
 * so a container that downloads anything fails to verify the certificate. On macOS the authorities are read from
 * the system keychains with {@code security}. Elsewhere the file stays empty and the image's own roots decide.
 */
@UtilityClass
final class HostRoots {

    // Exits cleanly without security, which only macOS has, so a host without a keychain writes nothing.
    private static final String EXPORT = "command -v security >/dev/null 2>&1 || exit 0; "
        + "exec security find-certificate -a -p \"$@\"";

    /**
     * Writes the host's trusted roots as PEM, or an empty file where the host has no keychain to read.
     *
     * @param destination the file to write
     * @throws IOException when the file cannot be written, or the export cannot start or fails, with the reason
     *                     the export gave
     */
    static void write(Path destination) throws IOException {
        export(
            destination, List.of(
                "sh", "-c", EXPORT, "sh", "/System/Library/Keychains/SystemRootCertificates.keychain",
                "/Library/Keychains/System.keychain"
            )
        );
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
