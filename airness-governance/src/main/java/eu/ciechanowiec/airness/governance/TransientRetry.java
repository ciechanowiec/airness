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
 * not connect is retried only a few times, so a registry that is down fails a build within seconds. When the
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
        Tally tally = new Tally();
        Sent sent = Sent.of(client, request);
        Optional<Duration> wait = this.wait(sent, tally);
        while (wait.isPresent()) {
            this.pause.pause(wait.orElseThrow());
            sent = Sent.of(client, request);
            wait = this.wait(sent, tally);
        }
        return sent.result(tally.attempts());
    }

    // How long to wait before the next attempt, empty when the answer stands, and counts the attempt and the wait.
    private Optional<Duration> wait(Sent sent, Tally tally) {
        tally.attempted();
        Optional<Integer> status = sent.response().map(HttpResponse::statusCode);
        boolean rateLimited = status.filter(code -> code == TOO_MANY_REQUESTS).isPresent();
        if (rateLimited) {
            return this.rateLimitWait(sent.response().orElseThrow(), tally);
        }
        boolean failed = status.map(TransientRetry::isServerError).orElse(true);
        if (!failed || tally.failures() >= this.pauses.size()) {
            return Optional.empty();
        }
        Duration wait = this.pauses.get(tally.failures());
        tally.failed();
        return Optional.of(wait);
    }

    private Optional<Duration> rateLimitWait(HttpResponse<String> response, Tally tally) {
        if (tally.rateLimitedFor().compareTo(this.rateLimitBudget) >= 0) {
            return Optional.empty();
        }
        int index = tally.rateLimits();
        Duration planned = index < this.pauses.size() ? this.pauses.get(index) : this.rateLimitCap;
        Duration wait = this.asked(response).orElse(planned);
        tally.rateLimited(wait);
        return Optional.of(wait);
    }

    // The wait a rate limit's Retry-After asks for in seconds, held between the floor and the cap.
    private Optional<Duration> asked(HttpResponse<String> response) {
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
     * One attempt: the answer, or the failure to connect or to be answered in time.
     *
     * @param response the answer, empty when the attempt failed
     * @param failure  the failure, empty when the attempt was answered
     */
    private record Sent(Optional<HttpResponse<String>> response, Optional<IOException> failure) {

        static Sent of(HttpClient client, HttpRequest request) throws InterruptedException {
            try {
                HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
                return new Sent(Optional.of(response), Optional.empty());
            } catch (IOException exception) {
                return new Sent(Optional.empty(), Optional.of(exception));
            }
        }

        HttpResponse<String> result(int attempts) throws IOException {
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
     * What one request has spent: its attempts, the server errors and failed connections among them, and the rate
     * limits it met with the time it waited for them.
     */
    private static final class Tally {

        private int attempts;
        private int failures;
        private int rateLimits;
        private Duration rateLimitedFor = Duration.ZERO;

        void attempted() {
            this.attempts++;
        }

        int attempts() {
            return this.attempts;
        }

        int failures() {
            return this.failures;
        }

        void failed() {
            this.failures++;
        }

        int rateLimits() {
            return this.rateLimits;
        }

        Duration rateLimitedFor() {
            return this.rateLimitedFor;
        }

        void rateLimited(Duration wait) {
            this.rateLimits++;
            this.rateLimitedFor = this.rateLimitedFor.plus(wait);
        }
    }
}
