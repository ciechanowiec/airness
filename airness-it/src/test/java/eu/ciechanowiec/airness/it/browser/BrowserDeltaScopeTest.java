package eu.ciechanowiec.airness.it.browser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

// Two linked routes, of which only /alpha imports the badge, and /gamma, which no page links to, swept with the delta
// profile after a change to /alpha alone, against the baseline the fixture records as its own origin's main branch.
@Tag("browser")
@ResourceLock("browser")
class BrowserDeltaScopeTest {

    private static final String SCOPE = """
        import json
        import sys
        from pathlib import Path
        result = Path(sys.argv[1])
        record = json.loads(result.read_text())
        scopes = [json.loads((result.parent / name).read_text()) for name in record['evidence']]
        assert len(scopes) == 1
        scope = scopes[0]
        assert scope['isComplete'] is False
        assert [route['target'] for route in scope['routes']] == ['/alpha']
        assert scope['stories'] == []
        assert scope['baseline'] and scope['branch'] == 'origin/main'
        """;

    private static final String SEEDED = """
        import json
        import sys
        report = json.load(open(sys.argv[1]))
        assert {'route': '/gamma'} in report['seededRoutes'], report['seededRoutes']
        assert '/gamma' in report['visitedRoutes']
        assert '/gamma' not in report['locations']
        """;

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
        assertEquals(0, Run.SCOPE_EVIDENCE.status(), Run.SCOPE_EVIDENCE::toString);
    }

    // Discovery requests the page no link reaches from the route inventory even in a scoped run, which covers it, and
    // the scope still keeps it from the passes, since the change does not reach it.
    @Test
    void discoveryRequestsAndCoversTheUnlinkedPageAndTheScopeKeepsItFromThePasses() {
        assertEquals(0, Run.SEEDED_DISCOVERY.status(), Run.SEEDED_DISCOVERY::toString);
    }

    private static final class Run {

        private static final Consumer FIXTURE = BrowserFixtures.committed(
            BrowserFixtures.generated(BrowserFixtures.prepared("browser-scope"), "create-scope-case"), "scope baseline"
        ).git("remote", "add", "origin", ".").git("update-ref", "refs/remotes/origin/main", "HEAD")
            .edit("src/app/alpha/page.tsx", page -> page + "\n/* change the first route only */\n");
        private static final Execution DELTA = BrowserFixtures.swept(FIXTURE, "browser_delta");
        private static final Execution SCOPE_EVIDENCE = FIXTURE.run(
            "browser_delta_scope",
            List.of(
                "python3", "-c", SCOPE, FIXTURE.directory().resolve("target/airness/node/module/e2e.json").toString()
            )
        );
        private static final Execution SEEDED_DISCOVERY = FIXTURE.run(
            "browser_delta_seeded",
            List.of(
                "python3", "-c", SEEDED,
                FIXTURE.directory().resolve("node_modules/.airness/e2e/test-results/airness-sweep/discovery.json")
                    .toString()
            )
        );
    }
}
