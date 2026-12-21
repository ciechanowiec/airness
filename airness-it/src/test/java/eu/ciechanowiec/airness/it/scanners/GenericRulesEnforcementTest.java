package eu.ciechanowiec.airness.it.scanners;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("scanners")
@ResourceLock("scanners")
class GenericRulesEnforcementTest {

    private static final String DEPRECATED_RUNTIME
        = "[.]github/workflows/ci[.]yml:9: actions/checkout@11bd7190[0-9a-f]+ - declares node20, .*node24 or later";

    // Checkout v4.2.2 declares node20 at its pinned commit, read from GitHub, and v7.0.1 declares node24.
    private static final String WORKFLOW = """
        name: 'Build'
        on: push
        permissions:
          contents: read
        jobs:
          build:
            runs-on: ubuntu-26.04
            steps:
              - uses: actions/checkout@11bd71901bbe5b1630ceea73d27597364c9af683 # v4.2.2
              - uses: actions/checkout@3d3c42e5aac5ba805825da76410c181273ba90b1 # v7.0.1
        """;

    @Test
    void theFindingsFailAnEnforcingDefaultBuild() {
        assertEquals(1, Run.ENFORCED.status(), Run.ENFORCED::toString);
    }

    @Test
    void theFirstPortedRuleStopsTheEnforcingBuild() {
        assertTrue(Run.ENFORCED.matches("image-assets [(]airness-governance-sources[)]"), Run.ENFORCED::toString);
    }

    @Test
    void anActionOnADeprecatedNodeRuntimeFailsADefaultBuild() {
        assertEquals(1, Run.RUNTIMES.status(), Run.RUNTIMES::toString);
    }

    @Test
    void actionRuntimesNameThePinnedActionAndTheRuntimeItDeclares() {
        assertTrue(Run.RUNTIMES.matches(DEPRECATED_RUNTIME), Run.RUNTIMES::toString);
    }

    @Test
    void anActionDeclaringNode24Passes() {
        assertFalse(Run.RUNTIMES.matches("ci[.]yml:10: actions/checkout@3d3c42e5"), Run.RUNTIMES::toString);
    }

    /**
     * The enforcing build of the consumer that carries every planted defect, and the Default build of a consumer of
     * its own whose workflow pins an action on a deprecated Node runtime, since action runtimes are bound at package,
     * after the batch of the other rules stops.
     */
    private static final class Run {

        private static final Execution ENFORCED = GenericRuleFixtures.enforced();
        private static final Consumer RUNTIMES_CONSUMER = Consumer.copy("action-runtimes")
            .write(".github/workflows/ci.yml", WORKFLOW);
        private static final Execution RUNTIMES = RUNTIMES_CONSUMER.maven("action_runtimes", "clean", "package");
    }
}
