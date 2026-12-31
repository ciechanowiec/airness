package eu.ciechanowiec.airness.maven.node.registry;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import eu.ciechanowiec.airness.maven.node.project.NpmRegistries;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * An npm registry on a free port of this machine that serves packed tarballs.
 *
 * <p>A request for anything else is answered as not found. Of several versions of one package, the one listed first is
 * the latest.
 */
public final class TarballRegistry implements AutoCloseable {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final HttpServer server;
    private final ExecutorService requests;
    private final List<Release> releases;

    private TarballRegistry(HttpServer server, List<Release> releases) {
        this.server = server;
        this.requests = Executors.newVirtualThreadPerTaskExecutor();
        this.releases = List.copyOf(releases);
    }

    /**
     * Starts a registry.
     *
     * @param releases the packages it serves
     * @return the running registry
     * @throws IOException when it cannot bind a port
     */
    public static TarballRegistry serving(List<Release> releases) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        TarballRegistry registry = new TarballRegistry(server, releases);
        server.setExecutor(registry.requests);
        server.createContext("/", registry::answer);
        server.start();
        return registry;
    }

    /**
     * Where it serves.
     *
     * @return its address, ending with a slash
     */
    public URI address() {
        InetSocketAddress bound = this.server.getAddress();
        return URI.create("http://" + bound.getAddress().getHostAddress() + ":" + bound.getPort() + "/");
    }

    /**
     * Stops it at once.
     */
    @Override
    public void close() {
        this.server.stop(0);
        this.requests.shutdownNow();
    }

    private void answer(HttpExchange exchange) throws IOException {
        try (exchange) {
            // The path is decoded, so a scoped name reads the same whether its slash was escaped or not.
            String asked = exchange.getRequestURI().getPath().substring(1);
            List<Release> versions = this.releases.stream()
                .filter(each -> asked.equals(each.content().name())).toList();
            List<Release> tarball = this.releases.stream().filter(each -> asked.equals(each.path())).toList();
            if (versions.isEmpty() && tarball.isEmpty()) {
                byte[] refusal = MAPPER.writeValueAsBytes(MAPPER.createObjectNode().put("error", "not found"));
                reply(exchange, HttpURLConnection.HTTP_NOT_FOUND, NpmRegistries.DOCUMENT, refusal);
            } else if (versions.isEmpty()) {
                byte[] content = tarball.getFirst().content().content();
                reply(exchange, HttpURLConnection.HTTP_OK, "application/octet-stream", content);
            } else {
                reply(exchange, HttpURLConnection.HTTP_OK, NpmRegistries.DOCUMENT, this.document(versions));
            }
        }
    }

    // What npm calls the packument: every version of a package, with its manifest, its publication and its tarball.
    private byte[] document(List<Release> versions) throws JsonProcessingException {
        Release latest = versions.getFirst();
        ObjectNode document = MAPPER.createObjectNode().put("name", latest.content().name());
        document.putObject("dist-tags").put("latest", latest.content().version());
        ObjectNode times = document.putObject("time").put("created", latest.published().toString())
            .put("modified", latest.published().toString());
        ObjectNode manifests = document.putObject("versions");
        for (Release version : versions) {
            times.put(version.content().version(), version.published().toString());
            ObjectNode manifest = version.content().manifest();
            manifest.putObject("dist").put("tarball", this.address().resolve(version.path()).toString())
                .put("integrity", version.content().integrity());
            manifests.set(version.content().version(), manifest);
        }
        return MAPPER.writeValueAsBytes(document);
    }

    private static void reply(HttpExchange exchange, int status, String type, byte[] body) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", type);
        exchange.sendResponseHeaders(status, body.length);
        exchange.getResponseBody().write(body);
    }

    /**
     * A package a registry serves.
     *
     * @param content   the package
     * @param published when the registry says it was published, which a release-age floor compares with today
     */
    public record Release(PackedPackage content, Instant published) {

        // The path npm gives a tarball: the package, a dash, and the file named after the package without its scope.
        private String path() {
            String name = this.content.name();
            return name + "/-/" + name.substring(name.lastIndexOf('/') + 1) + '-' + this.content.version() + ".tgz";
        }
    }
}
