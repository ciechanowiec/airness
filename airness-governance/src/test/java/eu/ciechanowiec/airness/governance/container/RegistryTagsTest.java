package eu.ciechanowiec.airness.governance.container;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import lombok.SneakyThrows;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class RegistryTagsTest {

    private static final String TOKEN_PATH = "/token";
    private static final String QUAY_REALM = "/v2/auth";
    private static final String CHALLENGE = "WWW-Authenticate";
    private static final String AUTHORIZATION = "Authorization";
    private static final int UNAUTHORIZED = 401;
    private static final int FORBIDDEN = 403;
    private static final String PUBLIC_TOKEN = "{\"token\":\"public\"}";
    private static final String DENIED = "{\"errors\":[{\"code\":\"DENIED\"}]}";
    private static final String TAG = "1.0";
    private static final String CURSOR = "last=";
    private static final int OK = 200;
    private static final int UNAVAILABLE = 503;
    private static final int NOT_FOUND = 404;
    private static final String TAGS = "/v2/example/image/tags/list";
    private static final int DIGEST_LENGTH = 64;
    private static final String MANIFEST_DIGEST = "sha256:" + "b".repeat(DIGEST_LENGTH);
    private final List<HttpServer> servers;

    RegistryTagsTest() {
        this.servers = new ArrayList<>();
    }

    @AfterEach
    void stopServers() {
        this.servers.forEach(server -> server.stop(0));
    }

    @Test
    void readsEveryCursorPageWithTheTokenTheChallengeLeadsTo() {
        List<String> scopes = new ArrayList<>();
        String base = this.server(
            exchange -> {
                String path = exchange.getRequestURI().getPath();
                if (path.endsWith(TOKEN_PATH)) {
                    scopes.add(exchange.getRequestURI().getQuery());
                    return new Response(OK, PUBLIC_TOKEN);
                }
                return challenged(exchange, TOKEN_PATH).orElseGet(() -> page(exchange));
            }
        );
        assertEquals(List.of(TAG, "2.0", "3.0"), RegistryTags.forHub(base).tags(image()));
        assertEquals(List.of("scope=repository:example/image:pull&service=registry.test"), scopes);
        assertEquals("https://registry-1.docker.io", RegistryTags.forHub("https://hub.docker.com").registry());
    }

    @Test
    void asksTheTokenServiceTheChallengeNamesWhereverItIs() {
        List<String> queries = new ArrayList<>();
        String base = this.server(
            exchange -> {
                if (QUAY_REALM.equals(exchange.getRequestURI().getPath())) {
                    queries.add(exchange.getRequestURI().getQuery());
                    return new Response(OK, "{\"access_token\":\"public\"}");
                }
                return challenged(exchange, QUAY_REALM + "?account=anonymous").orElseGet(() -> page(exchange));
            }
        );
        assertEquals(List.of(TAG, "2.0", "3.0"), new RegistryTags(base).tags(image()));
        assertEquals(List.of("account=anonymous&scope=repository:example/image:pull&service=registry.test"), queries);
    }

    @Test
    void readsARegistryThatAsksForNoTokenWithoutOne() {
        List<String> authorizations = new ArrayList<>();
        List<String> paths = new ArrayList<>();
        String base = this.server(
            exchange -> {
                authorizations.add(String.valueOf(exchange.getRequestHeaders().getFirst(AUTHORIZATION)));
                paths.add(exchange.getRequestURI().getPath());
                return new Response(OK, "{\"tags\":[\"1.0\"]}");
            }
        );
        RegistryTags registry = new RegistryTags(base);
        DockerReference atRoot = DockerReference.of(ImageReference.parse("mcr.test/runtime:" + TAG), TAG);
        assertEquals(List.of(TAG), registry.tags(image()));
        assertEquals(List.of(TAG), registry.tags(atRoot));
        assertEquals(List.of("null", "null"), authorizations);
        assertEquals(List.of(TAGS, "/v2/runtime/tags/list"), paths);
    }

    @Test
    void reusesTheTokenOfARepositoryForItsDigests() {
        List<String> tokens = new ArrayList<>();
        String base = this.server(
            exchange -> {
                if (exchange.getRequestURI().getPath().endsWith(TOKEN_PATH)) {
                    tokens.add(exchange.getRequestURI().getPath());
                    return new Response(OK, PUBLIC_TOKEN);
                }
                return challenged(exchange, TOKEN_PATH).orElseGet(() -> manifest(exchange, OK, MANIFEST_DIGEST));
            }
        );
        RegistryTags registry = new RegistryTags(base);
        assertEquals(MANIFEST_DIGEST, registry.digest(image(), TAG));
        assertEquals(MANIFEST_DIGEST, registry.digest(image(), "2.0"));
        assertEquals(List.of(TOKEN_PATH), tokens);
    }

    @Test
    void refusesWhatARegistryWillNotShowAnAnonymousReader() {
        String credentials = this.server(
            exchange -> {
                exchange.getResponseHeaders().set(CHALLENGE, "Basic realm=\"private\"");
                return new Response(UNAUTHORIZED, "");
            }
        );
        String silent = this.server(_ -> new Response(UNAUTHORIZED, ""));
        String tokenless = this.server(exchange -> tokenService(exchange, new Response(OK, "{}")));
        String denied = this.server(exchange -> tokenService(exchange, new Response(FORBIDDEN, "")));
        String unopened = this.server(exchange -> tokenService(exchange, new Response(OK, PUBLIC_TOKEN)));
        String forbidden = this.server(_ -> new Response(FORBIDDEN, DENIED));
        String hidden = this.server(_ -> new Response(NOT_FOUND, DENIED));
        assertAll(
            () -> assertThrows(RegistryRefusalException.class, () -> new RegistryTags(credentials).tags(image())),
            () -> assertThrows(RegistryRefusalException.class, () -> new RegistryTags(silent).tags(image())),
            () -> assertThrows(RegistryRefusalException.class, () -> new RegistryTags(tokenless).tags(image())),
            () -> assertThrows(RegistryRefusalException.class, () -> new RegistryTags(denied).tags(image())),
            () -> assertThrows(RegistryRefusalException.class, () -> new RegistryTags(unopened).tags(image())),
            () -> assertThrows(RegistryRefusalException.class, () -> new RegistryTags(forbidden).tags(image())),
            () -> assertThrows(RegistryRefusalException.class, () -> new RegistryTags(hidden).tags(image()))
        );
    }

    @Test
    void keepsAFailureApartFromARefusal() {
        String failing = this.server(_ -> new Response(UNAVAILABLE, "unavailable"));
        assertThrows(IllegalStateException.class, () -> new RegistryTags(failing).tags(image()));
        String closed = this.server(_ -> new Response(OK, ""));
        this.servers.removeLast().stop(0);
        assertThrows(UncheckedIOException.class, () -> new RegistryTags(closed).tags(image()));
        String insecure = this.server(
            exchange -> {
                exchange.getResponseHeaders().set(CHALLENGE, "Bearer realm=\"ftp://tokens.test/token\"");
                return new Response(UNAUTHORIZED, "");
            }
        );
        assertThrows(IllegalStateException.class, () -> new RegistryTags(insecure).tags(image()));
    }

    @Test
    void refusesRepeatedPaginationAndACatalogueWithoutTags() {
        String repeated = this.server(
            exchange -> {
                if (exchange.getRequestURI().getPath().endsWith(TOKEN_PATH)) {
                    return new Response(OK, PUBLIC_TOKEN);
                }
                exchange.getResponseHeaders().set("Link", '<' + TAGS + "?n=1000>; rel=\"next\"");
                return new Response(OK, "{\"tags\":[\"1.0\"]}");
            }
        );
        assertThrows(IllegalStateException.class, () -> RegistryTags.forHub(repeated).tags(image()));
        String missing = this.server(_ -> new Response(OK, "{}"));
        assertThrows(IllegalStateException.class, () -> RegistryTags.forHub(missing).tags(image()));
        String failure = this.server(_ -> new Response(UNAVAILABLE, "unavailable"));
        assertThrows(IllegalStateException.class, () -> RegistryTags.forHub(failure).tags(image()));
    }

    @Test
    void readsTheDigestATagNamesFromItsManifestHeaders() {
        String base = this.server(RegistryTagsTest::checkedManifest);
        assertEquals(MANIFEST_DIGEST, new RegistryTags(base).digest(image(), TAG));
    }

    @Test
    void refusesAManifestWithoutAValidDigest() {
        String missing = this.server(exchange -> manifest(exchange, OK, ""));
        assertThrows(IllegalStateException.class, () -> new RegistryTags(missing).digest(image(), TAG));
        String malformed = this.server(exchange -> manifest(exchange, OK, "sha256:short"));
        assertThrows(
            IllegalStateException.class, () -> new RegistryTags(malformed).digest(image(), TAG)
        );
        String absent = this.server(exchange -> manifest(exchange, NOT_FOUND, ""));
        assertThrows(RegistryRefusalException.class, () -> new RegistryTags(absent).digest(image(), TAG));
    }

    @Test
    void rejectsMalformedNamesAndPreservesAnEmptyCatalogue() {
        assertEquals(List.of(), RegistryTags.names("{\"tags\":[]}"));
        assertEquals(List.of("1.0", "latest"), RegistryTags.names("{\"tags\":[\"1.0\", \"latest\"]}"));
        assertThrows(IllegalStateException.class, () -> RegistryTags.names("{}"));
        assertThrows(IllegalStateException.class, () -> RegistryTags.names("{\"tags\":[\"bad/name\"]}"));
        assertThrows(IllegalStateException.class, () -> RegistryTags.names("{\"tags\":[\"1.0\",]}"));
    }

    private static DockerReference image() {
        return DockerReference.from(
            new DeclaredContainerImage("image", "example/image:1.0@sha256:" + "a".repeat(DIGEST_LENGTH))
        );
    }

    // The manifest request a digest lookup sends: a HEAD for the tag, authorized, accepting an image index.
    private static Response checkedManifest(HttpExchange exchange) {
        boolean token = exchange.getRequestURI().getPath().endsWith(TOKEN_PATH);
        Optional<Response> challenged = token ? Optional.empty() : challenged(exchange, TOKEN_PATH);
        if (challenged.isPresent()) {
            return challenged.orElseThrow();
        }
        if (!token) {
            assertEquals("HEAD", exchange.getRequestMethod());
            assertEquals("/v2/example/image/manifests/1.0", exchange.getRequestURI().getPath());
            assertEquals("Bearer public", exchange.getRequestHeaders().getFirst("Authorization"));
            String accepted = exchange.getRequestHeaders().getFirst("Accept");
            assertTrue(accepted.contains("application/vnd.oci.image.index.v1+json"), accepted);
        }
        return manifest(exchange, OK, MANIFEST_DIGEST);
    }

    // A registry that answers a token request, then the manifest request with the given status and digest header.
    private static Response manifest(HttpExchange exchange, int status, String digest) {
        if (exchange.getRequestURI().getPath().endsWith(TOKEN_PATH)) {
            return new Response(OK, PUBLIC_TOKEN);
        }
        if (!digest.isEmpty()) {
            exchange.getResponseHeaders().set("Docker-Content-Digest", digest);
        }
        return new Response(status, "");
    }

    // A registry whose token service gives the answer handed in, and which challenges every other request, the one
    // that carries a token included.
    private static Response tokenService(HttpExchange exchange, Response answer) {
        return exchange.getRequestURI().getPath().endsWith(TOKEN_PATH) ? answer : challenge(exchange, TOKEN_PATH);
    }

    // What a registry answers a request that carries no token: a challenge naming the token service on this server.
    private static Optional<Response> challenged(HttpExchange exchange, String realm) {
        return exchange.getRequestHeaders().containsKey(AUTHORIZATION)
            ? Optional.empty() : Optional.of(challenge(exchange, realm));
    }

    private static Response challenge(HttpExchange exchange, String realm) {
        String origin = "http://127.0.0.1:" + exchange.getLocalAddress().getPort();
        exchange.getResponseHeaders().set(
            CHALLENGE, "Bearer realm=\"" + origin + realm + "\",service=\"registry.test\""
        );
        return new Response(UNAUTHORIZED, "");
    }

    private static Response page(HttpExchange exchange) {
        assertEquals("Bearer public", exchange.getRequestHeaders().getFirst("Authorization"));
        String query = Optional.ofNullable(exchange.getRequestURI().getQuery()).orElse("");
        if (!query.contains(CURSOR)) {
            exchange.getResponseHeaders().set("Link", '<' + TAGS + "?last=2.0&n=1000>; rel=\"next\"");
            return new Response(OK, "{\"tags\":[\"1.0\",\"2.0\"]}");
        }
        return new Response(OK, "{\"tags\":[\"3.0\"]}");
    }

    @SneakyThrows
    private String server(Reply reply) {
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        this.servers.add(server);
        server.createContext("/", exchange -> respond(exchange, reply.response(exchange)));
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @SneakyThrows
    private static void respond(HttpExchange exchange, Response response) {
        byte[] content = response.body().getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(response.status(), content.length);
        try (exchange) {
            exchange.getResponseBody().write(content);
        }
    }

    @FunctionalInterface
    private interface Reply {

        Response response(HttpExchange exchange);
    }

    private record Response(int status, String body) {
    }
}
