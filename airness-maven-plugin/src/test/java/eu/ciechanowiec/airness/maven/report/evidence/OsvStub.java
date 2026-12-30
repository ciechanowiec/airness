package eu.ciechanowiec.airness.maven.report.evidence;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import eu.ciechanowiec.airness.maven.ArchiveServer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.SneakyThrows;

/**
 * An OSV API that answers each batch by what each query asks: a package URL, or a source package of an ecosystem at
 * a version, so one test can hold an image, its base and the releases of its base apart.
 *
 * <p>Asked about any version of a runtime, it knows the package, as the real OSV knows every runtime the harness names,
 * unless a test says otherwise. Such a question is left out of the ones a test reads back.
 */
public final class OsvStub implements AutoCloseable {

    private static final String QUERIES = "\"queries\"";

    private final ArchiveServer server;
    private final Map<String, List<String>> answers;

    public OsvStub() {
        this.server = new ArchiveServer();
        this.answers = new ConcurrentHashMap<>();
        this.server.beforeAnswer(this::batch);
    }

    /**
     * Lists an advisory for a query.
     *
     * @param query  a package URL, or {@code ecosystem name version}
     * @param id     the advisory's identifier
     * @param detail the advisory OSV returns for it
     * @return this stub
     */
    public OsvStub lists(String query, String id, String detail) {
        this.answers.merge(query, List.of(id), (left, right) -> Stream.concat(left.stream(), right.stream()).toList());
        this.server.serve("/v1/vulns/" + id, detail.getBytes(StandardCharsets.UTF_8));
        return this;
    }

    /**
     * Holds no advisory about any version of a package.
     *
     * @param known {@code ecosystem name}
     * @return this stub
     */
    public OsvStub unaware(String known) {
        this.answers.put(known + ' ', List.of());
        return this;
    }

    public OsvScan scan() {
        return OsvScan.of(this.server.uri("/").toString());
    }

    // The queries the batches asked, each as a package URL or as ecosystem, name and version.
    public List<String> asked() {
        return this.server.bodies().stream().filter(body -> body.contains(QUERIES)).flatMap(OsvStub::queries)
            .filter(query -> !query.endsWith(" ")).toList();
    }

    private static Stream<String> queries(String body) {
        try {
            return new ObjectMapper().readTree(body).path("queries").valueStream().map(OsvStub::key);
        } catch (JsonMappingException exception) {
            throw new IllegalStateException("A query body holds no JSON tree", exception);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("A query body is no JSON", exception);
        }
    }

    @Override
    public void close() {
        this.server.close();
    }

    @SneakyThrows
    private void batch() {
        String body = this.server.bodies().getLast();
        if (!body.contains(QUERIES)) {
            return;
        }
        String results = new ObjectMapper().readTree(body).path("queries").valueStream()
            .map(this::answer).collect(Collectors.joining(", ", "{\"results\": [", "]}"));
        this.server.serve("/v1/querybatch", results.getBytes(StandardCharsets.UTF_8));
    }

    private String answer(JsonNode query) {
        String key = key(query);
        List<String> silent = key.endsWith(" ") ? List.of("KNOWN") : List.of();
        return this.answers.getOrDefault(key, silent).stream().map(id -> "{\"id\": \"" + id + "\"}")
            .collect(Collectors.joining(", ", "{\"vulns\": [", "]}"));
    }

    private static String key(JsonNode query) {
        JsonNode queried = query.path("package");
        return queried.has("purl") ? queried.path("purl").asText()
            : queried.path("ecosystem").asText() + ' ' + queried.path("name").asText() + ' '
                + query.path("version").asText();
    }
}
