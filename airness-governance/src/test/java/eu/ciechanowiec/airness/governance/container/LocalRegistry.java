package eu.ciechanowiec.airness.governance.container;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * A registry on a loopback port that answers both protocols the reports read: Docker Hub's tag API, for an image
 * whose name starts with no host, and the OCI distribution API, for an image of any other registry, which every
 * host is routed to. It holds repositories by their path, refuses the ones it is told to as a private registry
 * does, fails the ones it is told to, and records every request it answers.
 */
final class LocalRegistry implements AutoCloseable {

    private static final Pattern HUB = Pattern.compile("^/v2/namespaces/([^/]+)/repositories/([^/]+)/tags(?:/(.+))?$");
    private static final Pattern CATALOGUE = Pattern.compile("^/v2/(.+)/tags/list$");
    private static final Pattern MANIFEST = Pattern.compile("^/v2/(.+)/manifests/([^/]+)$");
    private static final int OK = 200;
    private static final int NOT_FOUND = 404;
    // A failure no request is repeated after, so a test does not wait through the pauses of the retries.
    private static final int FAILURE = 400;
    private static final String HEAD = "HEAD";

    private final HttpServer server;
    private final Map<String, Map<String, String>> repositories;
    private final AtomicBoolean failing;
    private final List<String> requests;

    LocalRegistry() {
        try {
            this.server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
        this.repositories = new LinkedHashMap<>();
        this.failing = new AtomicBoolean();
        this.requests = Collections.synchronizedList(new ArrayList<>());
        this.server.createContext("/", this::answer);
        this.server.start();
    }

    // Holds a repository with its tags, each naming a digest.
    LocalRegistry holding(String repository, Map<String, String> tags) {
        this.repositories.put(repository, new LinkedHashMap<>(tags));
        return this;
    }

    // Fails every request a registry would answer, as a registry in an outage does.
    LocalRegistry failing() {
        this.failing.set(true);
        return this;
    }

    String origin() {
        return "http://127.0.0.1:" + this.server.getAddress().getPort();
    }

    List<String> requests() {
        return List.copyOf(this.requests);
    }

    // The registries of one run, with Docker Hub and every other host answered here.
    ImageRegistries registries() {
        return new ImageRegistries(this.origin(), _ -> new RegistryTags(this.origin()));
    }

    @Override
    public void close() {
        this.server.stop(0);
    }

    private void answer(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        this.requests.add(exchange.getRequestMethod() + ' ' + path);
        Answer answer = this.hub(path).or(() -> this.oci(exchange, path)).orElse(new Answer(NOT_FOUND, ""));
        byte[] body = answer.body().getBytes(StandardCharsets.UTF_8);
        boolean head = HEAD.equals(exchange.getRequestMethod());
        exchange.sendResponseHeaders(answer.status(), head || body.length == 0 ? -1 : body.length);
        try (exchange) {
            if (!head && body.length > 0) {
                exchange.getResponseBody().write(body);
            }
        }
    }

    private Optional<Answer> hub(String path) {
        Matcher matched = HUB.matcher(path);
        if (!matched.matches()) {
            return Optional.empty();
        }
        String repository = matched.group(1) + '/' + matched.group(2);
        return Optional.of(
            this.status(repository).orElseGet(() -> this.hubTags(repository, Optional.ofNullable(matched.group(3))))
        );
    }

    private Answer hubTags(String repository, Optional<String> tag) {
        Map<String, String> tags = this.held(repository);
        if (tag.isPresent()) {
            return new Answer(OK, "{\"digest\":\"" + tags.getOrDefault(tag.orElseThrow(), "") + "\"}");
        }
        String results = tags.keySet().stream().map(name -> "{\"name\":\"" + name + "\"}")
            .collect(Collectors.joining(","));
        return new Answer(OK, "{\"count\":" + tags.size() + ",\"results\":[" + results + "]}");
    }

    private Optional<Answer> oci(HttpExchange exchange, String path) {
        Matcher catalogue = CATALOGUE.matcher(path);
        if (catalogue.matches()) {
            return Optional.of(this.catalogue(catalogue.group(1)));
        }
        return Optional.of(MANIFEST.matcher(path)).filter(Matcher::matches).map(
            manifest -> this.status(manifest.group(1)).orElseGet(
                () -> this.digest(exchange, manifest.group(1), manifest.group(2))
            )
        );
    }

    private Answer catalogue(String repository) {
        return this.status(repository).orElseGet(
            () -> new Answer(
                OK, "{\"tags\":[" + this.held(repository).keySet().stream()
                    .map(tag -> '"' + tag + '"').collect(Collectors.joining(",")) + "]}"
            )
        );
    }

    private Answer digest(HttpExchange exchange, String repository, String tag) {
        exchange.getResponseHeaders().set("Docker-Content-Digest", this.held(repository).getOrDefault(tag, ""));
        return new Answer(OK, "");
    }

    private Map<String, String> held(String repository) {
        return Optional.ofNullable(this.repositories.get(repository)).orElseThrow();
    }

    // A failing registry, or a repository it does not hold, which a registry answers as unknown, as it answers one
    // it will not show an anonymous reader.
    private Optional<Answer> status(String repository) {
        boolean unknown = !this.repositories.containsKey(repository);
        Optional<Answer> failure = Optional.of(new Answer(FAILURE, "failure"))
            .filter(_ -> this.failing.get());
        return failure.or(
            () -> Optional.of(new Answer(NOT_FOUND, "{\"errors\":[{\"code\":\"NAME_UNKNOWN\"}]}")).filter(_ -> unknown)
        );
    }

    private record Answer(int status, String body) {
    }
}
