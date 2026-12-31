package eu.ciechanowiec.airness.it.browser;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.JsonText;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

// Two linked routes, of which only /alpha imports the badge, and /gamma, which no page links to, swept with the delta
// profile after a change to /alpha alone, against the baseline the fixture records as its own origin's main branch.
@Tag("browser")
@ResourceLock("browser")
class BrowserDeltaScopeTest {

    private static final String RESULTS = "target/airness/node/module/";
    private static final String GAMMA = "/gamma";

    @Test
    void aScopedSweepPassesThroughTheInstalledHarness() {
        assertEquals(0, Run.DELTA.status(), Run.DELTA::toString);
    }

    @Test
    void browserSweepReportsDeltaSweep() {
        assertTrue(BrowserFixtures.reports(Run.DELTA, "delta sweep:"), Run.DELTA::toString);
    }

    @Test
    void evidenceSelectsOnlyTheChangedAlphaRouteAndRecordsItsBaseline() {
        List<JsonNode> scopes = read(RESULTS + "e2e.json").path("evidence").valueStream()
            .map(name -> read(RESULTS + name.asText())).toList();
        assertEquals(1, scopes.size(), scopes::toString);
        JsonNode scope = scopes.getFirst();
        assertAll(
            () -> assertFalse(scope.path("isComplete").asBoolean(true), scope::toString),
            () -> assertEquals(
                List.of("/alpha"),
                scope.path("routes").valueStream().map(route -> route.path("target").asText()).toList()
            ),
            () -> assertTrue(scope.path("stories").isArray() && scope.path("stories").isEmpty(), scope::toString),
            () -> assertFalse(scope.path("baseline").asText().isEmpty(), scope::toString),
            () -> assertEquals("origin/main", scope.path("branch").asText())
        );
    }

    // Discovery requests the page no link reaches from the route inventory even in a scoped run, which covers it, and
    // the scope still keeps it from the passes, since the change does not reach it.
    @Test
    void discoveryRequestsAndCoversTheUnlinkedPageAndTheScopeKeepsItFromThePasses() {
        JsonNode discovery = read("node_modules/.airness/e2e/test-results/airness-sweep/discovery.json");
        assertAll(
            () -> assertTrue(
                discovery.path("seededRoutes").valueStream().anyMatch(JsonText.read("{\"route\": \"/gamma\"}")::equals),
                () -> discovery.path("seededRoutes").toString()
            ),
            () -> assertTrue(JsonText.texts(discovery.path("visitedRoutes")).contains(GAMMA)),
            () -> assertFalse(JsonText.texts(discovery.path("locations")).contains(GAMMA))
        );
    }

    private static JsonNode read(String relative) {
        return JsonText.read(Run.FIXTURE.read(relative).orElseThrow(() -> new AssertionError(Run.DELTA.toString())));
    }

    private static final class Run {

        private static final Consumer FIXTURE = BrowserFixtures.committed(
            BrowserFixtures.generated(BrowserFixtures.prepared("browser-scope"), "create-scope-case"), "scope baseline"
        ).git("remote", "add", "origin", ".").git("update-ref", "refs/remotes/origin/main", "HEAD")
            .edit("src/app/alpha/page.tsx", page -> page + "\n/* change the first route only */\n");
        private static final Execution DELTA = BrowserFixtures.swept(FIXTURE, "browser_delta");
    }
}
