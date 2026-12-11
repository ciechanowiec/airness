package eu.ciechanowiec.airness.governance.container;

import eu.ciechanowiec.airness.governance.TransientRetry;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Reads complete public OCI tag catalogues with cursor pagination, and the digest a tag names, from the manifest
 * the registry serves for it, authorizing as an anonymous reader the way the registry itself asks.
 *
 * <p>A registry that wants a token says so by answering an unauthorized request with a {@code Bearer} challenge,
 * which names the service that issues tokens and the name the registry knows itself by. The challenge is read
 * rather than assumed, because the registries differ: Docker Hub sends a reader to {@code auth.docker.io}, the
 * GitHub registry to its own {@code /token}, Quay to {@code /v2/auth}, and the Microsoft registry asks for no token
 * at all. A token is kept per repository for as long as the instance lives, so a catalogue and the digests read
 * after it share one.
 *
 * <p>A registry that refuses an anonymous reader, by asking for credentials, giving no token, or answering that
 * the repository is unknown, raises a {@link RegistryRefusalException}. Any other failure stays an ordinary one.
 */
final class RegistryTags implements ImageRegistry {

    static final String HUB = "https://hub.docker.com";
    private static final String HUB_REGISTRY = "https://registry-1.docker.io";
    private static final Pattern AUTHORIZATION_VALUE = Pattern.compile("\"(?:access_)?token\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern BEARER = Pattern.compile("(?i)^\\s*Bearer\\s+(?<parameters>.+)$");
    private static final Pattern PARAMETER = Pattern.compile("(?<name>[A-Za-z]+)\\s*=\\s*\"(?<value>[^\"]*)\"");
    private static final Pattern TAGS = Pattern.compile("\"tags\"\\s*:\\s*\\[([^]]*)]", Pattern.DOTALL);
    private static final Pattern TAG = Pattern.compile("\"([A-Za-z0-9_][A-Za-z0-9_.-]{0,127})\"");
    private static final Pattern NEXT = Pattern.compile("<([^>]+)>;\\s*rel=\"next\"");
    private static final int OK = 200;
    private static final int UNAUTHORIZED = 401;
    private static final int FORBIDDEN = 403;
    private static final int NOT_FOUND = 404;
    private static final Set<Integer> REFUSALS = Set.of(UNAUTHORIZED, FORBIDDEN, NOT_FOUND);
    private static final int PAGE_SIZE = 1000;
    private static final Pattern DIGEST = Pattern.compile("sha256:[0-9a-f]{64}");
    // A multi-platform image is served as an index, a single-platform one as a manifest, in either media family.
    private static final String MANIFESTS = String.join(
        ", ", "application/vnd.oci.image.index.v1+json", "application/vnd.docker.distribution.manifest.list.v2+json",
        "application/vnd.oci.image.manifest.v1+json", "application/vnd.docker.distribution.manifest.v2+json"
    );
    private static final String CHALLENGE = "WWW-Authenticate";
    private static final String SECURE = "https";
    private static final Duration TIMEOUT = Duration.ofSeconds(30);

    private final String registry;
    private final Map<String, String> tokens;

    /**
     * Reads one registry.
     *
     * @param registry registry API origin, such as {@code https://ghcr.io}
     */
    RegistryTags(String registry) {
        this.registry = registry;
        this.tokens = new ConcurrentHashMap<>();
    }

    static RegistryTags forHub(String hub) {
        return new RegistryTags(HUB.equals(hub) ? HUB_REGISTRY : hub);
    }

    /**
     * The registry API origin this instance reads.
     *
     * @return the origin
     */
    String registry() {
        return this.registry;
    }

    @Override
    public List<String> tags(DockerReference image) {
        String repository = repository(image);
        URI first = URI.create(this.registry + "/v2/" + repository + "/tags/list?n=" + PAGE_SIZE);
        List<String> names = new ArrayList<>();
        Set<URI> visited = new HashSet<>();
        Optional<URI> next = Optional.of(first);
        while (next.isPresent()) {
            URI page = next.orElseThrow();
            validate(page, first, visited);
            HttpResponse<String> response = this.authorized(page, repository, HttpRequest.Builder::GET);
            names.addAll(names(response.body()));
            next = response.headers().firstValue("Link").map(value -> next(first, value));
        }
        return names.stream().distinct().toList();
    }

    @Override
    public String digest(DockerReference image, String tag) {
        String repository = repository(image);
        URI manifest = URI.create(this.registry + "/v2/" + repository + "/manifests/" + tag);
        UnaryOperator<HttpRequest.Builder> head = request -> request
            .method("HEAD", HttpRequest.BodyPublishers.noBody()).header("Accept", MANIFESTS);
        return this.authorized(manifest, repository, head).headers().firstValue("Docker-Content-Digest")
            .filter(digest -> DIGEST.matcher(digest).matches())
            .orElseThrow(
                () -> new IllegalStateException("Registry returned no digest for " + image.name() + ':' + tag)
            );
    }

    // The path the registry API names the repository by: its namespace and name, or the name alone for a registry
    // that keeps repositories at its root.
    private static String repository(DockerReference image) {
        return image.namespace().isEmpty() ? image.repository() : image.namespace() + '/' + image.repository();
    }

    // Asks once with the token this repository already holds, if any. Without one, a registry that wants a token
    // answers with a challenge, and the request is asked again with the token the challenge leads to.
    private HttpResponse<String> authorized(URI uri, String repository, UnaryOperator<HttpRequest.Builder> method) {
        Optional<String> held = Optional.ofNullable(this.tokens.get(repository));
        HttpResponse<String> answered = this.send(uri, request(uri, method, held));
        if (answered.statusCode() == UNAUTHORIZED && held.isEmpty()) {
            String token = this.token(uri, answered, repository);
            this.tokens.put(repository, token);
            return checked(uri, this.send(uri, request(uri, method, Optional.of(token))));
        }
        return checked(uri, answered);
    }

    private static HttpRequest request(URI uri, UnaryOperator<HttpRequest.Builder> method, Optional<String> token) {
        HttpRequest.Builder request = method.apply(HttpRequest.newBuilder(uri).timeout(TIMEOUT));
        token.ifPresent(held -> request.header("Authorization", "Bearer " + held));
        return request.build();
    }

    private String token(URI uri, HttpResponse<String> unauthorized, String repository) {
        String challenge = unauthorized.headers().firstValue(CHALLENGE).orElseThrow(
            () -> new RegistryRefusalException("Registry refused an anonymous read of " + uri + " without a challenge")
        );
        Matcher bearer = BEARER.matcher(challenge);
        if (!bearer.matches()) {
            throw new RegistryRefusalException("Registry asks for credentials rather than an anonymous token: " + uri);
        }
        Map<String, String> parameters = PARAMETER.matcher(bearer.group("parameters")).results().collect(
            Collectors.toMap(
                match -> match.group("name").toLowerCase(Locale.ROOT), match -> match.group("value"),
                (first, _) -> first
            )
        );
        URI realm = this.realm(
            Optional.ofNullable(parameters.get("realm")).orElseThrow(
                () -> new RegistryRefusalException("Registry challenge names no token service: " + uri)
            )
        );
        String service = Optional.ofNullable(parameters.get("service"))
            .map(value -> "&service=" + URLEncoder.encode(value, StandardCharsets.UTF_8)).orElse("");
        String separator = Optional.ofNullable(realm.getQuery()).map(_ -> "&").orElse("?");
        URI issued = URI.create(realm + separator + "scope=repository:" + repository + ":pull" + service);
        HttpResponse<String> answered = this.send(issued, request(issued, HttpRequest.Builder::GET, Optional.empty()));
        if (answered.statusCode() != OK) {
            throw new RegistryRefusalException(
                "Registry refused an anonymous pull token with " + answered.statusCode() + " for " + uri
            );
        }
        return AUTHORIZATION_VALUE.matcher(answered.body()).results().map(match -> match.group(1)).findFirst()
            .orElseThrow(() -> new RegistryRefusalException("Registry supplied no anonymous pull token for " + uri));
    }

    // A token service the challenge names is asked over HTTPS, or over the scheme of the registry itself, which
    // only a registry on this machine answers on another one.
    private URI realm(String realm) {
        URI named = URI.create(realm);
        String scheme = URI.create(this.registry).getScheme();
        if (!SECURE.equals(named.getScheme()) && !scheme.equals(named.getScheme())) {
            throw new IllegalStateException("Registry names a token service that is not HTTPS: " + realm);
        }
        return named;
    }

    private static void validate(URI page, URI first, Set<URI> visited) {
        boolean origin = page.getAuthority().equals(first.getAuthority()) && page.getScheme().equals(first.getScheme());
        if (!origin || !page.getPath().equals(first.getPath()) || !visited.add(page)) {
            throw new IllegalStateException("Invalid or repeated registry pagination link: " + page);
        }
    }

    private HttpResponse<String> send(URI uri, HttpRequest request) {
        try (HttpClient client = HttpClient.newBuilder().connectTimeout(TIMEOUT).build()) {
            return TransientRetry.REGISTRIES.send(client, request);
        } catch (IOException exception) {
            throw new UncheckedIOException(
                "Registry is unreachable: " + uri + ": " + exception.getMessage(), exception
            );
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while reading the registry", exception);
        }
    }

    private static URI next(URI first, String header) {
        return NEXT.matcher(header).results().map(match -> first.resolve(match.group(1))).findFirst()
            .orElseThrow(() -> new IllegalStateException("Malformed registry pagination link"));
    }

    static List<String> names(String body) {
        String content = TAGS.matcher(body).results().map(match -> match.group(1)).findFirst()
            .orElseThrow(() -> new IllegalStateException("Registry response has no tag array"));
        return content.isBlank() ? List.of() : Arrays.stream(content.split(",", -1)).map(String::strip)
            .map(RegistryTags::name).toList();
    }

    private static String name(String value) {
        return TAG.matcher(value).results().filter(match -> match.group().equals(value)).map(match -> match.group(1))
            .findFirst().orElseThrow(() -> new IllegalStateException("Invalid registry tag: " + value));
    }

    // An answer that refuses the anonymous reader, after any token it asked for, is a refusal. Any other answer
    // but success is a failure.
    private static HttpResponse<String> checked(URI uri, HttpResponse<String> response) {
        int status = response.statusCode();
        if (REFUSALS.contains(status)) {
            throw new RegistryRefusalException("Registry refused an anonymous read with " + status + " for " + uri);
        }
        if (status != OK) {
            throw new IllegalStateException("Registry returned " + status + " for " + uri);
        }
        return response;
    }
}
