package eu.ciechanowiec.airness.governance;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Collection;
import java.util.Optional;
import java.util.function.Function;
import lombok.experimental.UtilityClass;

/**
 * Reads a page a publisher lists its releases on, for {@link PublisherAnswers} to keep.
 */
@UtilityClass
public final class PublisherPage {

    private static final Duration TIMEOUT = Duration.ofSeconds(30);
    private static final int OK = 200;
    private static final int NOT_FOUND = 404;

    /**
     * What an address answers with.
     *
     * @param address the address, without a credential
     * @return the page, empty when the address answers that nothing is there
     * @throws IllegalStateException when the address cannot be read or answers with a failure
     */
    public static Optional<String> fetched(String address) {
        HttpResponse<String> response = sent(address);
        return switch (response.statusCode()) {
            case OK -> Optional.of(response.body());
            case NOT_FOUND -> Optional.empty();
            default -> throw new IllegalStateException(address + " answered with HTTP " + response.statusCode());
        };
    }

    /**
     * The page an address lists releases on. A page that names no release, as an error page does, is a failure, so it
     * never replaces the last answer {@link PublisherAnswers} keeps.
     *
     * @param address  the address, without a credential
     * @param releases reads the releases a page names
     * @return the page
     * @throws IllegalStateException when the address cannot be read, answers with a failure or names no release
     */
    public static String listing(String address, Function<String, ? extends Collection<?>> releases) {
        String page = fetched(address).orElseThrow(
            () -> new IllegalStateException(address + " answered with HTTP " + NOT_FOUND)
        );
        if (releases.apply(page).isEmpty()) {
            throw new IllegalStateException(address + " names no release");
        }
        return page;
    }

    private static HttpResponse<String> sent(String address) {
        HttpRequest request = HttpRequest.newBuilder(URI.create(address)).timeout(TIMEOUT).GET().build();
        try (HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).build()) {
            return TransientRetry.REGISTRIES.send(client, request);
        } catch (IOException exception) {
            throw new IllegalStateException(address + " could not be read: " + exception.getMessage(), exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while reading " + address, exception);
        }
    }
}
