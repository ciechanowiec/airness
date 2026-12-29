package eu.ciechanowiec.airness.maven.node.project;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import eu.ciechanowiec.airness.maven.ArchiveServer;
import java.net.ConnectException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Gatherers;
import java.util.stream.IntStream;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * A registry that falls silent ends a request at its deadline, and one that stays silent is not asked forever.
 */
@Timeout(60)
class RegistryExchangeTest {

    private static final int MOST_UNANSWERED = 48;

    private static HttpRequest request(URI address) {
        return HttpRequest.newBuilder(address).build();
    }

    @Test
    @SneakyThrows
    void givesUpOnAnAnswerThatFallsSilentWithinItsBody() {
        try (SilentRegistry registry = new SilentRegistry(); HttpClient client = HttpClient.newHttpClient()) {
            RegistryExchange exchange = new RegistryExchange(client, Duration.ofSeconds(1));
            HttpTimeoutException failure = assertThrows(
                HttpTimeoutException.class, () -> exchange.send(request(registry.address()))
            );
            assertEquals("no whole answer within 1 seconds", failure.getMessage());
        }
    }

    @Test
    @SneakyThrows
    void asksARegistryThatNeverAnswersNoMoreAndAnotherOneAllTheSame() {
        try (
            SilentRegistry registry = new SilentRegistry();
            ArchiveServer answering = new ArchiveServer();
            HttpClient client = HttpClient.newHttpClient()
        ) {
            RegistryExchange exchange = new RegistryExchange(client, Duration.ofSeconds(1));
            long unanswered = IntStream.range(0, MOST_UNANSWERED).boxed().gather(
                Gatherers.mapConcurrent(
                    MOST_UNANSWERED, _ -> assertThrows(
                        HttpTimeoutException.class, () -> exchange.send(request(registry.address()))
                    )
                )
            ).count();
            assertEquals(MOST_UNANSWERED, unanswered, "every one of these is asked");
            int requests = registry.requests();
            IllegalStateException refused = assertThrows(
                IllegalStateException.class, () -> exchange.send(request(registry.address()))
            );
            assertTrue(String.valueOf(refused.getMessage()).contains("left 48 requests in a row unanswered"));
            assertEquals(requests, registry.requests(), "the silent registry is not asked again");
            byte[] body = "{}".getBytes(StandardCharsets.UTF_8);
            URI address = answering.serve("/kit", body);
            assertArrayEquals(body, exchange.send(request(address)).body());
        }
    }

    @Test
    @SneakyThrows
    void keepsTheFailureOfAConnectionThatIsRefused() {
        try (HttpClient client = HttpClient.newHttpClient()) {
            RegistryExchange exchange = new RegistryExchange(client, Duration.ofSeconds(30));
            assertThrows(
                ConnectException.class, () -> exchange.send(request(URI.create("http://127.0.0.1:9/kit")))
            );
        }
    }

    /**
     * A registry that answers every request with headers and the start of a body, and then nothing.
     */
    private static final class SilentRegistry implements AutoCloseable {

        private static final int SUCCESS = 200;
        private static final int PROMISED = 1000;

        private final HttpServer server;
        private final AtomicInteger requests;

        @SneakyThrows
        SilentRegistry() {
            this.server = HttpServer.create(
                new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), MOST_UNANSWERED
            );
            this.requests = new AtomicInteger();
            this.server.createContext("/", this::begin);
            this.server.start();
        }

        URI address() {
            return URI.create("http://127.0.0.1:" + this.server.getAddress().getPort() + "/kit");
        }

        int requests() {
            return this.requests.get();
        }

        // An exchange left open keeps its connection, on which the rest of the body never follows.
        @SneakyThrows
        private void begin(HttpExchange exchange) {
            this.requests.incrementAndGet();
            exchange.sendResponseHeaders(SUCCESS, PROMISED);
            exchange.getResponseBody().write("{\"time\":".getBytes(StandardCharsets.UTF_8));
            exchange.getResponseBody().flush();
        }

        @Override
        public void close() {
            this.server.stop(0);
        }
    }
}
