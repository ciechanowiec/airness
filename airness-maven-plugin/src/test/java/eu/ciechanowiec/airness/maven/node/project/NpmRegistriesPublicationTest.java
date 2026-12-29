package eu.ciechanowiec.airness.maven.node.project;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.zip.GZIPOutputStream;
import lombok.SneakyThrows;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * The publication times of a package are read from the whole document its registry holds, however it travels, and a
 * document that cannot be read names the registry.
 */
class NpmRegistriesPublicationTest {

    private static final String DOCUMENT = "{\"name\": \"kit\", \"versions\": {\"1.0.0\": {\"time\": {\"no\": \"x\"}}},"
        + " \"time\": {\"created\": \"2020-01-01T00:00:00.000Z\","
        + " \"1.0.0\": \"2020-01-02T00:00:00.000Z\", \"2.0.0\": 7}}";
    private static final Map<String, String> TIMES = Map.of(
        "created", "2020-01-01T00:00:00.000Z", "1.0.0", "2020-01-02T00:00:00.000Z"
    );

    private final DocumentServer server;
    private final NpmRegistries registries;

    NpmRegistriesPublicationTest() {
        this.server = new DocumentServer();
        this.registries = new NpmRegistries(
            Map.of("registry", this.server.registry()), HttpClient.newHttpClient()
        );
    }

    @AfterEach
    void stopServer() {
        this.server.close();
    }

    private void serve(String path, String text) {
        this.server.serve(path, text);
    }

    private String failure(String name) {
        return String.valueOf(
            assertThrows(IllegalStateException.class, () -> this.registries.publicationTimes(name)).getMessage()
        );
    }

    @Test
    void readsTheTimesOfADocumentWhetherItTravelsCompressedOrNot() {
        this.serve("/npm/plain", DOCUMENT);
        this.server.serveCompressed("/npm/@corp/kit", DOCUMENT);
        assertEquals(TIMES, this.registries.publicationTimes("plain"));
        assertEquals(TIMES, this.registries.publicationTimes("@corp/kit"));
        assertEquals(
            List.of("application/json", "application/json"), this.server.forms(),
            "the short form a listing is asked for in says no publication time"
        );
    }

    @Test
    void namesNoTokenThatNoRequestCanCarry() {
        String token = String.join("-", "kept", "secret");
        NpmRegistries broken = new NpmRegistries(
            Map.of("registry", "https://npm.corp/", "//npm.corp/:_authToken", token + '\n'),
            HttpClient.newHttpClient()
        );
        IllegalStateException failure = assertThrows(
            IllegalStateException.class, () -> broken.publicationTimes("kit")
        );
        StringWriter trace = new StringWriter();
        failure.printStackTrace(new PrintWriter(trace, true));
        assertTrue(trace.toString().contains("https://npm.corp/ cannot be asked"));
        assertFalse(trace.toString().contains(token), "neither the failure nor a cause of it quotes the token");
    }

    @Test
    void refusesADocumentThatUnpacksPastTheMostADocumentTakes() {
        this.server.serveCompressed("/npm/bomb", "{\"padding\": \"" + " ".repeat(300 << 20) + "\", \"time\": {}}");
        assertTrue(this.failure("bomb").endsWith("answered with no JSON document that can be read"));
    }

    @Test
    void readsNoTimeFromADocumentThatStatesNone() {
        this.serve("/npm/untimed", "{\"versions\": {\"1.0.0\": {}}}");
        this.serve("/npm/list", "[1, 2]");
        this.serve("/npm/null", "{\"time\": null}");
        assertEquals(Map.of(), this.registries.publicationTimes("untimed"));
        assertEquals(Map.of(), this.registries.publicationTimes("list"));
        assertEquals(Map.of(), this.registries.publicationTimes("null"));
    }

    @Test
    void namesTheRegistryRatherThanThePackageOfADocumentItCannotRead() {
        this.serve("/npm/page", "<html>");
        this.serve("/npm/cut", "{\"versions\": {\"1.0.0\": ");
        String registry = this.server.registry();
        assertEquals(registry + " answered 404", this.failure("missing"));
        assertEquals(registry + " answered 404", this.failure("@corp/missing"), "failures of one registry read alike");
        assertEquals(registry + " answered with no JSON document that can be read", this.failure("page"));
        assertEquals(registry + " answered with no JSON document that can be read", this.failure("cut"));
    }

    /**
     * A registry that holds documents, some of which travel compressed, and remembers the form each was asked for in.
     */
    private static final class DocumentServer implements AutoCloseable {

        private static final int SUCCESS = 200;
        private static final int NOT_FOUND = 404;
        private static final long NO_BODY = -1;

        private final HttpServer server;
        private final Map<String, byte[]> documents;
        private final Set<String> compressed;
        private final List<String> forms;

        @SneakyThrows
        DocumentServer() {
            this.server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            this.documents = new ConcurrentHashMap<>();
            this.compressed = new CopyOnWriteArraySet<>();
            this.forms = new CopyOnWriteArrayList<>();
            this.server.createContext("/", this::answer);
            this.server.start();
        }

        String registry() {
            return "http://127.0.0.1:" + this.server.getAddress().getPort() + "/npm/";
        }

        void serve(String path, String text) {
            this.documents.put(path, text.getBytes(StandardCharsets.UTF_8));
        }

        @SneakyThrows
        void serveCompressed(String path, String text) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (OutputStream gzip = new GZIPOutputStream(bytes)) {
                gzip.write(text.getBytes(StandardCharsets.UTF_8));
            }
            this.documents.put(path, bytes.toByteArray());
            this.compressed.add(path);
        }

        List<String> forms() {
            return List.copyOf(this.forms);
        }

        @SneakyThrows
        private void answer(HttpExchange exchange) {
            String path = exchange.getRequestURI().getPath();
            Optional<byte[]> document = Optional.ofNullable(this.documents.get(path));
            this.forms.add(exchange.getRequestHeaders().getFirst("Accept"));
            if (this.compressed.contains(path)) {
                exchange.getResponseHeaders().add("Content-Encoding", "gzip");
            }
            exchange.sendResponseHeaders(
                document.isPresent() ? SUCCESS : NOT_FOUND, document.map(body -> (long) body.length).orElse(NO_BODY)
            );
            if (document.isPresent()) {
                exchange.getResponseBody().write(document.orElseThrow());
            }
            exchange.close();
        }

        @Override
        public void close() {
            this.server.stop(0);
        }
    }
}
