package eu.ciechanowiec.airness.maven.report.evidence;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import eu.ciechanowiec.airness.governance.report.ReportAdvisory;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * Reads the known vulnerabilities of packages from the OSV database: npm and other language packages by their
 * package URLs, and a distribution's system packages by their source packages.
 *
 * <p>The npm SBOM names every resolved package by its package URL, which is what OSV's batch query takes, so the
 * scan needs no Docker, no credential and no lockfile reader of its own. A system package a shipped image holds is
 * asked as {@link OsvQuery} describes. It runs under the extended profile, for the npm packages at {@code package}
 * and for every package with the compliance report. A query or an advisory that cannot be read fails the scan: an
 * unreachable database is never a clean result. A query OSV answers in part, with a page token in place of the
 * rest of its vulnerabilities, is asked again with that token until no token comes back: OSV cuts a query short
 * when it runs long, and reading the first page alone would pass the vulnerabilities on the pages it never asked
 * for. A withdrawn advisory is passed over. The findings retain the database's aliases so project mitigations can
 * identify the exact advisory they address. An advisory without a rating takes that of the same package's advisories it
 * shares an identifier with, as a distribution's notice does with the vulnerabilities it answers.
 *
 * <p>A runtime no advisory names is asked about once more, without its version. OSV answers alike for a clean release
 * and for a package it holds nothing about, such as a feature release of Java the ecosystem never packaged, so a
 * runtime
 * it knows no advisory of in any version fails the scan rather than reading as clean.
 *
 * @param base   the OSV API, ending in a slash
 * @param client the HTTP client every request of one scan shares
 */
public record OsvScan(String base, HttpClient client) {

    /**
     * The public OSV API.
     */
    public static final String PUBLIC = "https://api.osv.dev/";

    private static final int BATCH = 1000;
    private static final int OK = 200;
    private static final Duration TIMEOUT = Duration.ofSeconds(60);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String NEXT_PAGE = "next_page_token";

    /**
     * A scan against one OSV API.
     *
     * @param base the API, ending in a slash
     * @return the scan
     */
    public static OsvScan of(String base) {
        return new OsvScan(
            base, HttpClient.newBuilder().connectTimeout(TIMEOUT).followRedirects(HttpClient.Redirect.NORMAL).build()
        );
    }

    /**
     * The findings and database-supplied advisory aliases of the given packages.
     *
     * @param purls  the package URLs of the resolved packages
     * @param module the module the packages belong to
     * @return one advisory per vulnerability and package, most severe first
     * @throws IllegalStateException when OSV cannot be read
     */
    public List<OsvAdvisory> findings(Collection<String> purls, String module) {
        return this.findingsOf(purls.stream().distinct().sorted().map(OsvQuery::purl).toList(), module);
    }

    /**
     * The findings and database-supplied advisory aliases of the given queries.
     *
     * @param queries the packages to ask about, each with the artifact its findings are reported against
     * @param module  the module the packages belong to
     * @return one advisory per vulnerability and query, most severe first
     * @throws IllegalStateException when OSV cannot be read or knows nothing about a runtime
     */
    public List<OsvAdvisory> findingsOf(List<OsvQuery> queries, String module) {
        List<OsvQuery> queried = queries.stream().distinct().toList();
        List<Map.Entry<OsvQuery, String>> found = IntStream.range(0, (queried.size() + BATCH - 1) / BATCH)
            .mapToObj(batch -> queried.subList(batch * BATCH, Math.min(queried.size(), (batch + 1) * BATCH)))
            .flatMap(this::batch).toList();
        this.requireKnown(queried, found.stream().map(Map.Entry::getKey).collect(Collectors.toUnmodifiableSet()));
        Map<String, JsonNode> details = found.stream().map(Map.Entry::getValue).distinct()
            .collect(Collectors.toUnmodifiableMap(id -> id, this::vulnerability));
        Map<String, List<OsvAdvisory>> held = found.stream()
            .map(entry -> Map.entry(entry.getKey(), Objects.requireNonNull(details.get(entry.getValue()))))
            .filter(entry -> !entry.getValue().has("withdrawn"))
            .map(entry -> OsvAdvisory.of(entry.getValue(), entry.getKey(), module))
            .collect(Collectors.groupingBy(finding -> finding.advisory().artifact()));
        return held.values().stream().flatMap(findings -> findings.stream().map(finding -> finding.rated(findings)))
            .sorted(Comparator.comparing(OsvAdvisory::advisory, ReportAdvisory.TRIAGE)).toList();
    }

    private void requireKnown(List<OsvQuery> queried, Set<OsvQuery> found) {
        List<OsvQuery> silent = queried.stream().filter(RuntimeQueries::asks).filter(query -> !found.contains(query))
            .map(OsvQuery::ofAnyVersion).toList();
        Set<OsvQuery> known = silent.isEmpty() ? Set.of()
            : this.batch(silent).map(Map.Entry::getKey).collect(Collectors.toUnmodifiableSet());
        List<String> unknown = silent.stream().filter(query -> !known.contains(query))
            .map(query -> query.artifact() + " as " + query.name() + " of " + query.ecosystem()).toList();
        if (!unknown.isEmpty()) {
            throw new IllegalStateException(
                "OSV holds no advisory about any version of " + unknown
                    + ", so its known vulnerabilities cannot be looked up; run a release line it covers"
            );
        }
    }

    // Each query with the identifier of every vulnerability OSV lists for it.
    private Stream<Map.Entry<OsvQuery, String>> batch(List<OsvQuery> queries) {
        return this.pages(queries.stream().map(query -> new Query(query, "")).toList());
    }

    // One page of every query, followed by the pages OSV still holds for the queries it answered in part.
    private Stream<Map.Entry<OsvQuery, String>> pages(List<Query> queries) {
        Map<String, Object> body = Map.of("queries", queries.stream().map(Query::body).toList());
        JsonNode results = this.send(
            HttpRequest.newBuilder(URI.create(this.base + "v1/querybatch")).timeout(TIMEOUT)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(ReportJson.encode(body))).build()
        ).path("results");
        if (!results.isArray() || results.size() != queries.size()) {
            throw new IllegalStateException("OSV answered " + results.size() + " result(s) for " + queries.size());
        }
        List<Map.Entry<OsvQuery, String>> found = IntStream.range(0, queries.size()).boxed().flatMap(
            index -> results.get(index).path("vulns").valueStream()
                .map(vulnerability -> Map.entry(queries.get(index).query(), vulnerability.path("id").asText()))
        ).toList();
        List<Query> unfinished = IntStream.range(0, queries.size())
            .filter(index -> !results.get(index).path(NEXT_PAGE).asText().isEmpty())
            .mapToObj(index -> new Query(queries.get(index).query(), results.get(index).path(NEXT_PAGE).asText()))
            .toList();
        return Stream.concat(found.stream(), unfinished.isEmpty() ? Stream.empty() : this.pages(unfinished));
    }

    private JsonNode vulnerability(String id) {
        return this.send(
            HttpRequest.newBuilder(URI.create(this.base + "v1/vulns/" + id)).timeout(TIMEOUT).GET().build()
        );
    }

    private JsonNode send(HttpRequest request) {
        try {
            HttpResponse<String> response = this.client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != OK) {
                throw new IllegalStateException(
                    "OSV answered " + response.statusCode() + " for " + request.uri()
                        + ", so the npm vulnerability scan"
                        + " fails rather than passing without it"
                );
            }
            return parsed(request.uri(), response.body());
        } catch (IOException exception) {
            throw new IllegalStateException(
                "OSV could not be read at " + request.uri() + ", so the npm vulnerability scan fails rather than"
                    + " passing without it",
                exception
            );
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while reading OSV", exception);
        }
    }

    private static JsonNode parsed(URI address, String body) {
        try {
            return JSON.readTree(body);
        } catch (JsonMappingException exception) {
            throw new IllegalStateException("OSV returned an invalid JSON tree at " + address, exception);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("OSV could not be read at " + address, exception);
        }
    }

    /**
     * One package query of a batch.
     *
     * @param query the package asked about
     * @param token the page token OSV returned for the package, empty for its first page
     */
    private record Query(OsvQuery query, String token) {

        Map<String, Object> body() {
            return this.query.body(this.token);
        }
    }
}
