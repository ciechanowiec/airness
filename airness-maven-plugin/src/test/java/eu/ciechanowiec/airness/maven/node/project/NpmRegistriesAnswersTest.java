package eu.ciechanowiec.airness.maven.node.project;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import eu.ciechanowiec.airness.governance.PublisherAnswers;
import eu.ciechanowiec.airness.maven.RecordingServer;
import eu.ciechanowiec.airness.maven.TlsServers;
import java.net.http.HttpClient;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/**
 * The versions a registry listed lately stand in while it cannot be read, unless a credential read them.
 */
@Timeout(120)
class NpmRegistriesAnswersTest {

    private static final String PACKAGE = "/npm/kit";
    private static final String LISTING = "{\"versions\": {\"1.0.0\": {}, \"1.1.0\": {}}}";
    private static final String REFUSED = "http://127.0.0.1/kit";

    @TempDir
    private Path directory;

    @Test
    @SneakyThrows
    void readsTheLastListingOfARegistryThatCannotBeRead() {
        try (TlsServers tls = TlsServers.of(this.directory)) {
            RecordingServer server = tls.server();
            NpmRegistries registries = registries(tls, Map.of("registry", server.uri("/npm/")));
            PublisherAnswers answers = PublisherAnswers.in(this.directory.resolve("answers"));
            server.answer(PACKAGE, LISTING);
            assertEquals(List.of("1.0.0", "1.1.0"), registries.versions("kit", answers));
            server.redirect(PACKAGE, REFUSED);
            assertAll(
                () -> assertEquals(List.of("1.0.0", "1.1.0"), registries.versions("kit", answers)),
                () -> assertEquals(1, answers.standIns().size()),
                () -> assertThrows(IllegalStateException.class, () -> registries.versions("other", answers))
            );
        }
    }

    @Test
    @SneakyThrows
    void keepsNoListingACredentialRead() {
        try (TlsServers tls = TlsServers.of(this.directory)) {
            RecordingServer server = tls.server();
            NpmRegistries registries = registries(
                tls, Map.of("registry", server.uri("/npm/"), "//" + server.authority() + "/:_authToken", "word")
            );
            PublisherAnswers answers = PublisherAnswers.in(this.directory.resolve("answers"));
            server.answer(PACKAGE, LISTING);
            assertEquals(List.of("1.0.0", "1.1.0"), registries.versions("kit", answers));
            server.redirect(PACKAGE, REFUSED);
            assertThrows(IllegalStateException.class, () -> registries.versions("kit", answers));
        }
    }

    @Test
    @SneakyThrows
    void readsAListingItMayKeepWithNoCredentialOfADeeperPath() {
        try (TlsServers tls = TlsServers.of(this.directory)) {
            RecordingServer server = tls.server();
            server.answer(PACKAGE, LISTING);
            NpmRegistries registries = registries(
                tls, Map.of("registry", server.uri("/npm/"), "//" + server.authority() + "/npm/kit/:_authToken", "word")
            );
            registries.versions("kit", PublisherAnswers.in(this.directory.resolve("answers")));
            assertEquals(List.of(Optional.empty()), server.credentials(), "a token belongs to the registry's address");
        }
    }

    private static NpmRegistries registries(TlsServers tls, Map<String, String> config) {
        HttpClient client = NpmRegistries.clientBuilder().sslContext(tls.context()).build();
        return new NpmRegistries(config, client);
    }
}
