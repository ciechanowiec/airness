package eu.ciechanowiec.airness.it.scanners;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.NodeProjectSteps;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

// The harness looks Node.js, pnpm, Maven and the JDK up under names other ecosystems of OSV file their advisories by.
// A source that dries up, or that never covers the next feature release of Java, answers with nothing, which reads as
// a clean result. So each source is asked about a release everybody knows to be vulnerable, and has to say so.
@Tag("scanners")
class RuntimeAdvisoriesTest {

    private static final int OK = 200;
    private static final Duration TIMEOUT = Duration.ofSeconds(60);

    @Test
    void bitnamiListsAdvisoriesOfAVulnerableNode() {
        assertListsAdvisories("Bitnami", "node", "26.0.0");
    }

    @Test
    void npmListsAdvisoriesOfAVulnerablePnpm() {
        assertListsAdvisories("npm", "pnpm", "10.0.0");
    }

    @Test
    void mavenCentralListsAdvisoriesOfAVulnerableMaven() {
        assertListsAdvisories("Maven", "org.apache.maven:maven-core", "3.6.3");
    }

    @Test
    void ubuntuListsAdvisoriesOfTheFirstReleaseOfTheJavaTheToolchainPins() {
        String major = NodeProjectSteps.pinned("jdk").split("[.+]", 2)[0];
        String ubuntu = NodeProjectSteps.pinned("ubuntu").replaceFirst("^(\\d+\\.\\d+).*", "$1");
        assertListsAdvisories("Ubuntu:" + ubuntu + ":LTS", "openjdk-" + major, major + "-99");
    }

    @SneakyThrows
    private static void assertListsAdvisories(String ecosystem, String name, String version) {
        String query = "{\"package\": {\"ecosystem\": \"%s\", \"name\": \"%s\"}, \"version\": \"%s\"}".formatted(
            ecosystem, name, version
        );
        try (HttpClient client = HttpClient.newBuilder().connectTimeout(TIMEOUT).build()) {
            HttpResponse<String> answer = client.send(
                HttpRequest.newBuilder(URI.create("https://api.osv.dev/v1/query")).timeout(TIMEOUT)
                    .POST(HttpRequest.BodyPublishers.ofString(query)).build(),
                HttpResponse.BodyHandlers.ofString()
            );
            assertEquals(OK, answer.statusCode(), answer::body);
            assertTrue(answer.body().contains("\"vulns\""), () -> query + " found nothing: " + answer.body());
        }
    }
}
