package eu.ciechanowiec.airness.governance.container;

import eu.ciechanowiec.airness.governance.TransientRetry;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Reads public tag metadata from Docker Hub's versioned HTTP API.
 *
 * <p>A repository Docker Hub will not show an anonymous reader, private or absent, raises a
 * {@link RegistryRefusalException}.
 */
final class DockerHub implements ImageRegistry {

    private static final Pattern COUNT = Pattern.compile("\"count\"\\s*:\\s*(?<count>[0-9]+)");
    private static final Pattern NAME = Pattern.compile(
        "\"name\"\\s*:\\s*\"(?<name>[A-Za-z0-9_][A-Za-z0-9_.-]{0,127})\""
    );
    private static final Pattern DIGEST = Pattern.compile(
        "\"digest\"\\s*:\\s*\"(?<digest>sha256:[0-9a-f]{64})\""
    );
    private static final Duration TIMEOUT = Duration.ofSeconds(30);
    private static final int PAGE_SIZE = 100;
    private static final int ANONYMOUS_TAG_LIMIT = 1000;
    private static final int MAX_PAGES = ANONYMOUS_TAG_LIMIT / PAGE_SIZE;
    private static final int OK = 200;
    // A private repository is answered as an unknown one, or as one that needs credentials.
    private static final Set<Integer> REFUSALS = Set.of(401, 403, 404);

    private final String base;

    DockerHub(String base) {
        this.base = base.replaceAll("/$", "");
    }

    @Override
    public List<String> tags(DockerReference image) {
        String first = this.fetch(this.tagsUri(image, 1));
        int count = count(first);
        if (count > ANONYMOUS_TAG_LIMIT) {
            return RegistryTags.forHub(this.base).tags(image);
        }
        List<String> found = this.pages(image, first);
        // Fewer tags than the count is a listing cut short, which could hide the newest release. More is a count
        // that lags a tag pushed since it was taken, and the pages read to the end already hold every tag.
        if (found.size() < count) {
            throw new IllegalStateException(
                "Docker Hub reported " + count + " tag(s) but returned only " + found.size()
                    + " for " + image.name()
            );
        }
        return found;
    }

    // Read page after page until one comes back short, rather than as many pages as the count implies, since the
    // count can lag the tags it counts in either direction.
    private List<String> pages(DockerReference image, String first) {
        List<String> found = new ArrayList<>(names(first));
        List<String> page = names(first);
        for (int number = 2; page.size() == PAGE_SIZE && number <= MAX_PAGES; number++) {
            page = names(this.fetch(this.tagsUri(image, number)));
            found.addAll(page);
        }
        return List.copyOf(found);
    }

    @Override
    public String digest(DockerReference image, String tag) {
        String body = this.fetch(this.tagUri(image, tag));
        List<String> digests = DIGEST.matcher(body).results().map(result -> result.group("digest")).toList();
        if (digests.isEmpty()) {
            throw new IllegalStateException("Docker Hub returned no digest for " + image.name() + ':' + tag);
        }
        return digests.getLast();
    }

    private URI tagsUri(DockerReference image, int page) {
        return URI.create(
            this.repositoryUri(image) + "/tags?page_size=" + PAGE_SIZE + "&page=" + page
        );
    }

    private URI tagUri(DockerReference image, String tag) {
        return URI.create(this.repositoryUri(image) + "/tags/" + tag);
    }

    private String repositoryUri(DockerReference image) {
        return this.base + "/v2/namespaces/" + image.namespace()
            + "/repositories/" + image.repository();
    }

    private String fetch(URI uri) {
        HttpRequest request = HttpRequest.newBuilder(uri).timeout(TIMEOUT).GET().build();
        try (HttpClient client = HttpClient.newBuilder().connectTimeout(TIMEOUT).build()) {
            return body(uri, TransientRetry.REGISTRIES.send(client, request));
        } catch (IOException exception) {
            throw new UncheckedIOException(
                "Docker Hub is unreachable: " + uri + ": " + exception.getMessage(), exception
            );
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while querying Docker Hub", exception);
        }
    }

    private static String body(URI uri, HttpResponse<String> response) {
        if (REFUSALS.contains(response.statusCode())) {
            throw new RegistryRefusalException(
                "Docker Hub refused an anonymous read with " + response.statusCode() + " for " + uri
            );
        }
        if (response.statusCode() != OK) {
            throw new IllegalStateException(
                "Docker Hub returned " + response.statusCode() + " for " + uri
            );
        }
        return response.body();
    }

    private static int count(String body) {
        return Integer.parseInt(
            COUNT.matcher(body).results().map(result -> result.group("count")).findFirst()
                .orElseThrow(() -> new IllegalStateException("Docker Hub response has no tag count"))
        );
    }

    private static List<String> names(String body) {
        return NAME.matcher(body).results().map(result -> result.group("name")).toList();
    }
}
