package eu.ciechanowiec.airness.maven.toolchain;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import lombok.experimental.UtilityClass;

/**
 * The SHA-256 of an archive at an address, computed while it downloads, so no copy of it is kept.
 */
@UtilityClass
final class ArchiveDigest {

    private static final int OK = 200;

    /**
     * Downloads the archive and gives its SHA-256.
     *
     * @param address the address of the archive
     * @return the SHA-256, as lowercase hexadecimal
     * @throws IllegalStateException when the archive cannot be downloaded
     */
    static String sha256(URI address) {
        HttpRequest request = HttpRequest.newBuilder(address).GET().build();
        try (HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).build()) {
            return digest(address, client.send(request, HttpResponse.BodyHandlers.ofInputStream()));
        } catch (IOException exception) {
            throw new IllegalStateException("Could not download " + address + ": " + exception.getMessage(), exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while downloading " + address, exception);
        }
    }

    private static String digest(URI address, HttpResponse<InputStream> response) throws IOException {
        try (DigestInputStream stream = new DigestInputStream(response.body(), algorithm())) {
            if (response.statusCode() != OK) {
                throw new IllegalStateException(address + " answered with HTTP " + response.statusCode());
            }
            stream.transferTo(OutputStream.nullOutputStream());
            return HexFormat.of().formatHex(stream.getMessageDigest().digest());
        }
    }

    private static MessageDigest algorithm() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("This JDK computes no SHA-256", exception);
        }
    }
}
