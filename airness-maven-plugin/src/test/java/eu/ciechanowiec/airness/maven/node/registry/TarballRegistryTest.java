package eu.ciechanowiec.airness.maven.node.registry;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import eu.ciechanowiec.airness.maven.node.registry.TarballRegistry.Release;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TarballRegistryTest {

    private static final int OK = 200;
    private static final int NOT_FOUND = 404;
    private static final Instant PUBLISHED = Instant.parse("2020-01-01T00:00:00Z");
    private static final String NODE = "@airness/node";
    private static final String VERSION = "1.0.0-SNAPSHOT";

    @TempDir
    private Path directory;

    @Test
    @SneakyThrows
    void describesAScopedPackageAsPnpmAsksForIt() {
        Path tarball = Tarballs.packed(this.directory.resolve("node.tgz"), NODE, VERSION, "export {}\n");
        try (TarballRegistry registry = TarballRegistry.serving(List.of(release(tarball)))) {
            JsonNode document = new ObjectMapper().readTree(get(registry, "@airness%2Fnode").body());
            JsonNode distribution = document.path("versions").path(VERSION).path("dist");
            assertEquals(VERSION, document.path("dist-tags").path("latest").asText());
            assertEquals(PUBLISHED.toString(), document.path("time").path(VERSION).asText());
            assertEquals(PackedPackage.read(tarball).integrity(), distribution.path("integrity").asText());
            URI address = URI.create(distribution.path("tarball").asText());
            assertEquals(registry.address().resolve("@airness/node/-/node-1.0.0-SNAPSHOT.tgz"), address);
            assertArrayEquals(Files.readAllBytes(tarball), get(registry, address.getPath().substring(1)).body());
        }
    }

    @Test
    @SneakyThrows
    void servesEveryPackageAndCallsTheFirstVersionOfOneTheLatest() {
        List<Release> releases = List.of(
            release(Tarballs.packed(this.directory.resolve("a.tgz"), "library", "2.0.0", "a")),
            release(Tarballs.packed(this.directory.resolve("b.tgz"), "library", "3.0.0", "b")),
            release(Tarballs.packed(this.directory.resolve("c.tgz"), "other", "1.0.0", "c"))
        );
        try (TarballRegistry registry = TarballRegistry.serving(releases)) {
            JsonNode document = new ObjectMapper().readTree(get(registry, "library").body());
            assertEquals("2.0.0", document.path("dist-tags").path("latest").asText());
            assertTrue(document.path("versions").has("3.0.0"), document::toString);
            assertEquals(OK, get(registry, "other").statusCode());
        }
    }

    @Test
    @SneakyThrows
    void answersWhatItDoesNotServeAsNotFound() {
        try (TarballRegistry registry = TarballRegistry.serving(List.of())) {
            assertEquals(NOT_FOUND, get(registry, "react").statusCode());
        }
    }

    @Test
    void refusesATarballWithoutAManifest() {
        Path tarball = Tarballs.withoutManifest(this.directory.resolve("empty.tgz"));
        IOException refusal = assertThrows(IOException.class, () -> PackedPackage.read(tarball));
        assertTrue(refusal.toString().contains("packs no package/package.json"), refusal::toString);
    }

    @SneakyThrows
    private static Release release(Path tarball) {
        return new Release(PackedPackage.read(tarball), PUBLISHED);
    }

    @SneakyThrows
    private static HttpResponse<byte[]> get(TarballRegistry registry, String path) {
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(
                HttpRequest.newBuilder(URI.create(registry.address() + path)).build(),
                HttpResponse.BodyHandlers.ofByteArray()
            );
        }
    }
}
