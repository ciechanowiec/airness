package eu.ciechanowiec.airness.governance.dependency;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.sun.net.httpserver.HttpServer;
import eu.ciechanowiec.airness.governance.PublisherAnswers;
import eu.ciechanowiec.airness.governance.maven.DeclaredCoordinate;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The version check reads the answer Maven Central already gave that day rather than asking again, and never keeps a
 * page that lists no version in place of the last answer.
 */
class DependencyFreshnessAnswersTest {

    private static final List<OwnedCoordinate> DECLARED = List.of(
        new OwnedCoordinate("pom.xml", new DeclaredCoordinate("sample", "library", "1.0.0"))
    );
    private static final String LISTING = "<metadata><version>3.0.0</version></metadata>";

    @TempDir
    private Path directory;

    @Test
    void neverKeepsAPageThatListsNoVersionInPlaceOfTheLastAnswer() {
        AtomicReference<String> page = new AtomicReference<>(LISTING);
        HttpServer server = serving(page::get);
        try {
            String registry = "http://127.0.0.1:" + server.getAddress().getPort() + "/";
            Path kept = this.directory.resolve("answers");
            assertEquals("3.0.0", latest(registry, PublisherAnswers.in(kept)));
            for (String error : List.of("<html><body>Unavailable</body></html>", "<!DOCTYPE html><p>Unavailable", "")) {
                page.set(error);
                PublisherAnswers answers = PublisherAnswers.in(kept);
                assertEquals("3.0.0", latest(registry, answers), error);
                assertEquals(1, answers.standIns().size(), error);
            }
        } finally {
            server.stop(0);
        }
    }

    @Test
    void readsTheVersionsOfADependencyFromTheAnswerCentralGaveThatDay() {
        String central = "https://repo1.maven.org/maven2/";
        PublisherAnswers answers = PublisherAnswers.in(this.directory.resolve("answers"));
        answers.answer(
            central + "sample/library/maven-metadata.xml", () -> LISTING
        );
        assertAll(
            () -> assertEquals("3.0.0", latest(central, answers)),
            () -> assertEquals(1, answers.keptAnswers(), "the check read the kept answer rather than asking Central")
        );
    }

    private static String latest(String registry, PublisherAnswers answers) {
        return new DependencyFreshnessCheck(DECLARED, registry, answers).updates().getFirst().latest();
    }

    @SneakyThrows
    private static HttpServer serving(Supplier<String> page) {
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext(
            "/", exchange -> {
                byte[] body = page.get().getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, body.length == 0 ? -1 : body.length);
                try (exchange) {
                    exchange.getResponseBody().write(body);
                }
            }
        );
        server.start();
        return server;
    }
}
