package eu.ciechanowiec.airness.governance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntFunction;
import lombok.SneakyThrows;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * Verifies that a registry request is sent again after a transient failure and never otherwise.
 */
class TransientRetryTest {

    private static final int OK = 200;
    private static final int NOT_FOUND = 404;
    private static final int TOO_MANY_REQUESTS = 429;
    private static final int UNAVAILABLE = 503;
    private static final Duration FIRST_PAUSE = Duration.ofMillis(10);
    private static final Duration SECOND_PAUSE = Duration.ofMillis(20);
    private static final Duration CAP = Duration.ofSeconds(5);
    private static final Duration BUDGET = Duration.ofSeconds(12);
    private static final Duration SHORT_TIMEOUT = Duration.ofMillis(300);
    private static final int ATTEMPTS = 3;

    private final List<HttpServer> servers;
    private final ExecutorService executor;
    private final List<Duration> waited;
    private final AtomicInteger requests;
    private final CountDownLatch held;

    TransientRetryTest() {
        this.servers = new ArrayList<>();
        this.executor = Executors.newVirtualThreadPerTaskExecutor();
        this.waited = new ArrayList<>();
        this.requests = new AtomicInteger();
        this.held = new CountDownLatch(1);
    }

    @AfterEach
    void stopServers() {
        this.held.countDown();
        this.servers.forEach(server -> server.stop(0));
        this.executor.shutdownNow();
    }

    @Test
    @SneakyThrows
    void answersAfterAServerErrorAndARateLimitWaitingAsTheRateLimitAsks() {
        URI uri = this.server(
            request -> switch (request) {
                case 1 -> new Answer(UNAVAILABLE, "");
                case 2 -> new Answer(TOO_MANY_REQUESTS, "1");
                default -> new Answer(OK, "");
            }
        );
        HttpResponse<String> response = this.retry().send(client(), get(uri));
        assertEquals(OK, response.statusCode(), "the third attempt is answered");
        assertEquals(ATTEMPTS, this.requests.get(), "after two transient failures");
        assertEquals(List.of(FIRST_PAUSE, Duration.ofSeconds(1)), this.waited, "the rate limit sets its own wait");
    }

    // An attempt may hold a permit that bounds the requests under way, which a wait of minutes must not keep.
    @Test
    @SneakyThrows
    void waitsOnlyBetweenAttempts() {
        URI uri = this.server(_ -> new Answer(UNAVAILABLE, ""));
        List<String> steps = new ArrayList<>();
        TransientRetry retry = new TransientRetry(
            List.of(FIRST_PAUSE, SECOND_PAUSE), CAP, BUDGET, _ -> steps.add("wait")
        );
        TransientRetry.Attempt<Void> attempt = () -> {
            steps.add("start");
            HttpResponse<Void> answer = client().send(get(uri), HttpResponse.BodyHandlers.discarding());
            steps.add("end");
            return answer;
        };
        HttpResponse<Void> response = retry.send(attempt);
        assertEquals(UNAVAILABLE, response.statusCode());
        assertEquals(List.of("start", "end", "wait", "start", "end", "wait", "start", "end"), steps);
    }

    @Test
    @SneakyThrows
    void waitsNoLongerThanTheCapWhateverARateLimitAsks() {
        URI uri = this.server(request -> request == 1 ? new Answer(TOO_MANY_REQUESTS, "120") : new Answer(OK, ""));
        assertEquals(OK, this.retry().send(client(), get(uri)).statusCode(), "the second attempt is answered");
        assertEquals(List.of(CAP), this.waited, "a two-minute Retry-After waits only as long as the cap");
    }

    /**
     * A registry turns a CI runner away with 429 for minutes at a time, far longer than a server error lasts, so a
     * rate limit is tried again after the attempts a server error gets are spent, a cap apart once the planned
     * waits are.
     */
    @Test
    @SneakyThrows
    void waitsOutARateLimitLongerThanTheAttemptsAServerErrorGets() {
        int answered = 6;
        URI uri = this.server(request -> new Answer(request < answered ? TOO_MANY_REQUESTS : OK, ""));
        assertEquals(OK, this.retry().send(client(), get(uri)).statusCode(), "the rate limit is outlasted");
        assertEquals(answered, this.requests.get(), "after five rate limits, more than a server error is tried");
        assertEquals(
            List.of(FIRST_PAUSE, SECOND_PAUSE, CAP, CAP, CAP), this.waited,
            "the planned waits first, then the cap"
        );
    }

    @Test
    @SneakyThrows
    void returnsTheLastRateLimitOnceItsTimeIsSpent() {
        URI uri = this.server(_ -> new Answer(TOO_MANY_REQUESTS, ""));
        assertEquals(
            TOO_MANY_REQUESTS, this.retry().send(client(), get(uri)).statusCode(),
            "a rate limit that outlasts the time allowed is returned for the caller to refuse"
        );
        assertEquals(
            List.of(FIRST_PAUSE, SECOND_PAUSE, CAP, CAP, CAP), this.waited,
            "waiting stops once the waits reach the time allowed for rate limits"
        );
        assertEquals(6, this.requests.get(), "the attempt after the last wait is the one returned");
    }

    /**
     * A registry that asks for no wait at all on every attempt would otherwise never spend the time allowed for
     * rate limits, so it would be asked again without end.
     */
    @Test
    @SneakyThrows
    void stopsARateLimitThatAsksForNoWaitOnceItsTimeIsSpent() {
        URI uri = this.server(_ -> new Answer(TOO_MANY_REQUESTS, "0"));
        assertEquals(TOO_MANY_REQUESTS, this.retry().send(client(), get(uri)).statusCode(), "the rate limit stands");
        assertEquals(
            Collections.nCopies(Math.toIntExact(BUDGET.toSeconds()), Duration.ofSeconds(1)), this.waited,
            "each Retry-After of zero waits a second, so the time allowed runs out"
        );
    }

    @Test
    @SneakyThrows
    void givesAServerErrorAfterRateLimitsOnlyItsOwnAttempts() {
        URI uri = this.server(request -> new Answer(request <= ATTEMPTS ? TOO_MANY_REQUESTS : UNAVAILABLE, ""));
        assertEquals(UNAVAILABLE, this.retry().send(client(), get(uri)).statusCode(), "the server error stands");
        assertEquals(
            List.of(FIRST_PAUSE, SECOND_PAUSE, CAP, FIRST_PAUSE, SECOND_PAUSE), this.waited,
            "the rate limits spend none of the attempts a server error gets"
        );
    }

    @Test
    @SneakyThrows
    void returnsTheLastServerErrorForTheCallerToRefuseWhenEveryAttemptMeetsOne() {
        URI uri = this.server(_ -> new Answer(UNAVAILABLE, ""));
        assertEquals(UNAVAILABLE, this.retry().send(client(), get(uri)).statusCode(), "the last answer is returned");
        assertEquals(ATTEMPTS, this.requests.get(), "after every attempt was made");
        assertEquals(List.of(FIRST_PAUSE, SECOND_PAUSE), this.waited, "with the planned waits between them");
    }

    @Test
    @SneakyThrows
    void returnsAnyOtherAnswerAtOnce() {
        URI uri = this.server(_ -> new Answer(NOT_FOUND, ""));
        assertEquals(NOT_FOUND, this.retry().send(client(), get(uri)).statusCode(), "a 404 is the registry's answer");
        assertEquals(1, this.requests.get(), "so it is asked once");
        assertEquals(List.of(), this.waited, "and nothing is waited for");
    }

    @Test
    @SneakyThrows
    void answersAfterARequestThatTimedOut() {
        // The first request is held unanswered until the test ends, so it times out however fast the machine is.
        URI uri = this.server(
            request -> {
                if (request == 1) {
                    hold(this.held);
                }
                return new Answer(OK, "");
            }
        );
        HttpRequest request = HttpRequest.newBuilder(uri).timeout(SHORT_TIMEOUT).GET().build();
        assertEquals(OK, this.retry().send(client(), request).statusCode(), "the attempt after the timeout answers");
        assertEquals(List.of(FIRST_PAUSE), this.waited, "after one planned wait");
    }

    @Test
    void failsNamingTheAttemptsWhenNoAttemptConnects() {
        URI uri = this.server(_ -> new Answer(OK, ""));
        this.servers.forEach(server -> server.stop(0));
        IOException failure = assertThrows(IOException.class, () -> this.retry().send(client(), get(uri)));
        String message = String.valueOf(failure.getMessage());
        assertTrue(message.contains("failed on each of 3 attempts"), message);
        assertEquals(List.of(FIRST_PAUSE, SECOND_PAUSE), this.waited, "with the planned waits between them");
    }

    private TransientRetry retry() {
        return new TransientRetry(List.of(FIRST_PAUSE, SECOND_PAUSE), CAP, BUDGET, this.waited::add);
    }

    private static HttpClient client() {
        return HttpClient.newHttpClient();
    }

    private static HttpRequest get(URI uri) {
        return HttpRequest.newBuilder(uri).GET().build();
    }

    @SneakyThrows
    private static void hold(CountDownLatch latch) {
        latch.await();
    }

    @SneakyThrows
    private URI server(IntFunction<Answer> answers) {
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setExecutor(this.executor);
        server.createContext("/", exchange -> this.respond(exchange, answers));
        server.start();
        this.servers.add(server);
        return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/tags");
    }

    @SneakyThrows
    private void respond(HttpExchange exchange, IntFunction<Answer> answers) {
        Answer answer = answers.apply(this.requests.incrementAndGet());
        if (answer.status() == TOO_MANY_REQUESTS && !answer.retryAfter().isEmpty()) {
            exchange.getResponseHeaders().set("Retry-After", answer.retryAfter());
        }
        byte[] body = "{}".getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(answer.status(), body.length);
        try (OutputStream output = exchange.getResponseBody()) {
            output.write(body);
        }
    }

    /**
     * What the fixture registry answers one request with.
     *
     * @param status     the HTTP status
     * @param retryAfter the {@code Retry-After} a rate limit carries, empty for none
     */
    private record Answer(int status, String retryAfter) {
    }
}
