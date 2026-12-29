package eu.ciechanowiec.airness.maven.node.project;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Sends the requests of one build to npm registries, a bounded number at once and each for a bounded time.
 *
 * <p>The timeout of an {@link HttpRequest} ends once the headers arrive, so a registry that falls silent within a body
 * would hold the build forever. The deadline here covers the whole answer. A host that leaves many requests in a row
 * unanswered, as one behind a VPN that is off does, is not asked again, because every package would otherwise wait out
 * the same silence.
 */
final class RegistryExchange {

    // Enough requests at once to read the documents of hundreds of packages within a minute, few enough not to look
    // like abuse. A request that waits to be sent again holds no permit, so every such wait passes at once.
    private static final int MOST_AT_ONCE = 16;
    private static final Semaphore IN_FLIGHT = new Semaphore(MOST_AT_ONCE);
    // Three rounds of requests, as many as one request is given.
    private static final int MOST_UNANSWERED = 3 * MOST_AT_ONCE;

    private final HttpClient client;
    private final Duration deadline;
    private final Map<String, AtomicInteger> unanswered;

    /**
     * An exchange that has asked no registry yet.
     *
     * @param client   the client that sends the requests
     * @param deadline how long one request may take, from its sending to the end of the answer's body
     */
    RegistryExchange(HttpClient client, Duration deadline) {
        this.client = client;
        this.deadline = deadline;
        this.unanswered = new ConcurrentHashMap<>();
    }

    /**
     * Sends a request once.
     *
     * @param request the request
     * @return the whole answer
     * @throws IOException           when no whole answer came in time
     * @throws IllegalStateException when the host left so many requests unanswered that it is not asked again
     * @throws InterruptedException  when interrupted while waiting
     */
    HttpResponse<byte[]> send(HttpRequest request) throws IOException, InterruptedException {
        AtomicInteger silence = this.unanswered.computeIfAbsent(
            String.valueOf(request.uri().getRawAuthority()), _ -> new AtomicInteger()
        );
        IN_FLIGHT.acquire();
        try {
            if (silence.get() >= MOST_UNANSWERED) {
                throw new IllegalStateException(
                    NpmRegistries.redacted(request.uri().resolve("/").toString()) + " is not asked again, because it"
                        + " left " + MOST_UNANSWERED + " requests in a row unanswered"
                );
            }
            HttpResponse<byte[]> response = this.answered(request);
            silence.set(0);
            return response;
        } catch (HttpTimeoutException exception) {
            silence.incrementAndGet();
            throw exception;
        } finally {
            IN_FLIGHT.release();
        }
    }

    private HttpResponse<byte[]> answered(HttpRequest request) throws IOException, InterruptedException {
        CompletableFuture<HttpResponse<byte[]>> answer = this.client.sendAsync(
            request, HttpResponse.BodyHandlers.limiting(
                HttpResponse.BodyHandlers.ofByteArray(), RegistryDocument.MOST_BYTES
            )
        );
        try {
            return answer.get(this.deadline.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException exception) {
            HttpTimeoutException silent = new HttpTimeoutException(
                "no whole answer within " + this.deadline.toSeconds() + " seconds"
            );
            silent.initCause(exception);
            throw silent;
        } catch (ExecutionException exception) {
            throw failure(exception);
        } finally {
            // Closes the connection of an answer given up on, and does nothing to one that came whole.
            answer.cancel(true);
        }
    }

    // The failure the client raised, which says whether the registry fell silent, or a new one around any other.
    private static IOException failure(ExecutionException exception) {
        return Optional.ofNullable(exception.getCause()).filter(IOException.class::isInstance)
            .map(IOException.class::cast).orElseGet(() -> new IOException(exception));
    }
}
