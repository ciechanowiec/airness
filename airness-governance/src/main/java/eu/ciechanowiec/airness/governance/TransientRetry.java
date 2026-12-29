package eu.ciechanowiec.airness.governance;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Sends a registry request again when it fails in a way that passes: a connection that fails or times out, a
 * rate limit (429) or a server error (5xx). Any other answer, a 404 among them, is returned at once for the
 * caller to judge. A rate limit is waited out for longer than the other failures, because a registry such as Maven
 * Central turns the shared addresses of a CI runner away for minutes at a time, while a server that fails or does
 * not connect is retried only a few times, so one request to a registry that is down fails within seconds. When the
 * attempts or the time allowed for rate limits run out, the last answer is returned, which the caller refuses as
 * before, and when the last attempt does not connect the request fails naming how often it was tried, so a
 * registry that cannot be read never passes a check.
 */
public final class TransientRetry {

    /**
     * What registry lookups use: a server error or a failed connection is tried three times, two and then six
     * seconds apart. A rate limit is tried again for up to five minutes of waiting, as long as each
     * {@code Retry-After} asks up to a minute, or else two seconds, six seconds and then a minute apart.
     */
    public static final TransientRetry REGISTRIES = new TransientRetry(
        List.of(Duration.ofSeconds(2), Duration.ofSeconds(6)), Duration.ofMinutes(1), Duration.ofMinutes(5),
        Thread::sleep
    );

    private static final int TOO_MANY_REQUESTS = 429;
    private static final int SERVER_ERROR_FLOOR = 500;
    private static final int SERVER_ERROR_CEILING = 599;
    private static final Pattern SECONDS = Pattern.compile("\\d{1,9}");
    /**
     * The shortest wait a rate limit's {@code Retry-After} may ask for. A registry that answered every attempt with
     * {@code Retry-After: 0} would otherwise spend none of the time allowed for rate limits and be asked again
     * without end, so a wait counts at least this long and the attempts stay bounded.
     */
    private static final Duration RATE_LIMIT_FLOOR = Duration.ofSeconds(1);

    private final List<Duration> pauses;
    private final Duration rateLimitCap;
    private final Duration rateLimitBudget;
    private final Pause pause;

    /**
     * Names how long to wait before each further attempt and how waiting is done.
     *
     * @param pauses          the wait before each attempt after a server error or a failed connection, so one more
     *                        attempt than there are waits, and the first waits after a rate limit
     * @param rateLimitCap    the longest wait a rate limit's {@code Retry-After} may ask for, and the wait after a
     *                        rate limit once the planned waits are spent
     * @param rateLimitBudget how long rate limits are waited for in all before the last one is returned
     * @param pause           how a wait is spent
     */
    TransientRetry(List<Duration> pauses, Duration rateLimitCap, Duration rateLimitBudget, Pause pause) {
        this.pauses = List.copyOf(pauses);
        this.rateLimitCap = rateLimitCap;
        this.rateLimitBudget = rateLimitBudget;
        this.pause = pause;
    }

    /**
     * Sends the request, again after a transient failure, until it is answered otherwise or the attempts or the
     * time allowed for rate limits run out.
     *
     * @param client  the client that sends the request
     * @param request the request
     * @return the first answer that is neither a rate limit nor a server error, or the last answer
     * @throws IOException          when the last attempt failed to connect or timed out, the message naming the
     *                              attempts
     * @throws InterruptedException when interrupted while sending or waiting
     */
    public HttpResponse<String> send(HttpClient client, HttpRequest request) throws IOException, InterruptedException {
        return this.send(() -> client.send(request, HttpResponse.BodyHandlers.ofString()));
    }

    /**
     * Makes an attempt, again after a transient failure, as {@link #send(HttpClient, HttpRequest)} does. The waits lie
     * outside the attempts, so an attempt that holds a permit while it is under way holds none while it waits.
     *
     * @param <T>     what the answer's body is read as
     * @param attempt one attempt to send a request
     * @return the first answer that is neither a rate limit nor a server error, or the last answer
     * @throws IOException          when the last attempt failed to connect or timed out, the message naming the
     *                              attempts
     * @throws InterruptedException when interrupted while sending or waiting
     */
    public <T> HttpResponse<T> send(Attempt<T> attempt) throws IOException, InterruptedException {
        Tally tally = Tally.START;
        Sent<T> sent = Sent.of(attempt);
        Optional<Tally> next = this.next(sent, tally);
        while (next.isPresent()) {
            tally = next.orElseThrow();
            this.pause.pause(tally.before());
            sent = Sent.of(attempt);
            next = this.next(sent, tally);
        }
        return sent.result(tally.attempts());
    }

    // What the request has spent once it waits for another attempt, empty when the answer stands.
    private <T> Optional<Tally> next(Sent<T> sent, Tally tally) {
        Optional<HttpResponse<T>> rateLimit = sent.response()
            .filter(response -> response.statusCode() == TOO_MANY_REQUESTS);
        if (rateLimit.isPresent()) {
            return this.afterRateLimit(rateLimit.orElseThrow(), tally);
        }
        boolean failed = sent.response().map(response -> isServerError(response.statusCode())).orElse(true);
        return failed ? this.afterFailure(tally) : Optional.empty();
    }

    private Optional<Tally> afterFailure(Tally tally) {
        int index = tally.failures();
        return index < this.pauses.size() ? Optional.of(tally.failed(this.pauses.get(index))) : Optional.empty();
    }

    private Optional<Tally> afterRateLimit(HttpResponse<?> response, Tally tally) {
        if (tally.rateLimitedFor().compareTo(this.rateLimitBudget) >= 0) {
            return Optional.empty();
        }
        int index = tally.rateLimits();
        Duration planned = index < this.pauses.size() ? this.pauses.get(index) : this.rateLimitCap;
        return Optional.of(tally.rateLimited(this.asked(response).orElse(planned)));
    }

    // The wait a rate limit's Retry-After asks for in seconds, held between the floor and the cap.
    private Optional<Duration> asked(HttpResponse<?> response) {
        return response.headers().firstValue("Retry-After")
            .map(String::strip)
            .filter(value -> SECONDS.matcher(value).matches())
            .map(value -> Duration.ofSeconds(Long.parseLong(value)))
            .map(asked -> asked.compareTo(RATE_LIMIT_FLOOR) < 0 ? RATE_LIMIT_FLOOR : asked)
            .map(asked -> asked.compareTo(this.rateLimitCap) > 0 ? this.rateLimitCap : asked);
    }

    private static boolean isServerError(int status) {
        return status >= SERVER_ERROR_FLOOR && status <= SERVER_ERROR_CEILING;
    }

    /**
     * How a wait between attempts is spent.
     */
    @FunctionalInterface
    public interface Pause {

        /**
         * Waits.
         *
         * @param duration how long
         * @throws InterruptedException when interrupted while waiting
         */
        void pause(Duration duration) throws InterruptedException;
    }

    /**
     * One attempt to send a request.
     *
     * @param <T> what the answer's body is read as
     */
    @FunctionalInterface
    public interface Attempt<T> {

        /**
         * Sends the request once.
         *
         * @return the answer
         * @throws IOException          when no answer came
         * @throws InterruptedException when interrupted while sending
         */
        HttpResponse<T> send() throws IOException, InterruptedException;
    }

    /**
     * One attempt: the answer, or the failure to connect or to be answered in time.
     *
     * @param <T>      what the answer's body is read as
     * @param response the answer, empty when the attempt failed
     * @param failure  the failure, empty when the attempt was answered
     */
    private record Sent<T>(Optional<HttpResponse<T>> response, Optional<IOException> failure) {

        static <T> Sent<T> of(Attempt<T> attempt) throws InterruptedException {
            try {
                return new Sent<>(Optional.of(attempt.send()), Optional.empty());
            } catch (IOException exception) {
                return new Sent<>(Optional.empty(), Optional.of(exception));
            }
        }

        HttpResponse<T> result(int attempts) throws IOException {
            if (this.failure.isPresent()) {
                IOException exception = this.failure.orElseThrow();
                throw new IOException(
                    "failed on each of " + attempts + " attempts, the last with: " + exception.getMessage(), exception
                );
            }
            return this.response.orElseThrow();
        }
    }

    /**
     * What one request has spent: the server errors and failed connections it waited after, the rate limits it
     * waited after and the time it waited for them, and the wait before its next attempt.
     *
     * @param failures       the waits after a server error or a failed connection
     * @param rateLimits     the waits after a rate limit
     * @param rateLimitedFor the time waited after rate limits in all
     * @param before         the wait before the next attempt
     */
    private record Tally(int failures, int rateLimits, Duration rateLimitedFor, Duration before) {

        static final Tally START = new Tally(0, 0, Duration.ZERO, Duration.ZERO);

        Tally failed(Duration pause) {
            return new Tally(this.failures + 1, this.rateLimits, this.rateLimitedFor, pause);
        }

        Tally rateLimited(Duration pause) {
            return new Tally(this.failures, this.rateLimits + 1, this.rateLimitedFor.plus(pause), pause);
        }

        // Every wait came before one more attempt, so the attempts are one more than the waits.
        int attempts() {
            return this.failures + this.rateLimits + 1;
        }
    }
}
