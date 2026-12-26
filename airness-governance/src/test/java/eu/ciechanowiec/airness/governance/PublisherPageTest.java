package eu.ciechanowiec.airness.governance;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.Optional;
import lombok.SneakyThrows;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * A page is what its address answers with, a missing page is told apart from a failure, and an address that cannot be
 * read fails.
 */
class PublisherPageTest {

    private final HttpServer server;

    @SneakyThrows
    PublisherPageTest() {
        this.server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        this.server.start();
    }

    @AfterEach
    void stop() {
        this.server.stop(0);
    }

    // The address of a path that answers with a status and the text "page".
    private String answering(String path, int status) {
        this.server.createContext(
            path, exchange -> {
                byte[] body = "page".getBytes(UTF_8);
                exchange.sendResponseHeaders(status, body.length);
                try (exchange) {
                    exchange.getResponseBody().write(body);
                }
            }
        );
        return "http://127.0.0.1:" + this.server.getAddress().getPort() + path;
    }

    @Test
    void readsAPageAndTellsAMissingOneFromAFailure() {
        String found = this.answering("/found", 200);
        String missing = this.answering("/missing", 404);
        String refused = this.answering("/refused", 403);
        assertAll(
            () -> assertEquals(Optional.of("page"), PublisherPage.fetched(found)),
            () -> assertEquals("page", PublisherPage.listing(found, List::of)),
            () -> assertEquals(Optional.empty(), PublisherPage.fetched(missing)),
            () -> assertThrows(IllegalStateException.class, () -> PublisherPage.listing(missing, List::of)),
            () -> assertThrows(IllegalStateException.class, () -> PublisherPage.fetched(refused)),
            () -> assertThrows(
                IllegalStateException.class, () -> PublisherPage.listing(found, _ -> List.of()),
                "a page that names no release is no listing"
            )
        );
    }

    @Test
    void failsWithTheAddressWhenNothingAnswers() {
        String address = this.answering("/gone", 200);
        this.server.stop(0);
        IllegalStateException failure = assertThrows(
            IllegalStateException.class, () -> PublisherPage.fetched(address)
        );
        assertTrue(String.valueOf(failure.getMessage()).startsWith(address), failure::toString);
    }
}
