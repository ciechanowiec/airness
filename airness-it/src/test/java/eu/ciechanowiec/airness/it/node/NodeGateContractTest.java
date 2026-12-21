package eu.ciechanowiec.airness.it.node;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("node")
@ResourceLock("node")
class NodeGateContractTest {

    private static final String NOT_APPLICABLE = "\"status\": \"not-applicable\"";
    private static final String MISMATCH = "the result file the clean build left does not match";

    @Test
    void wiringWritesItsResultInTheContract() {
        assertTrue(result("wiring", "\"gate\": \"wiring\""), MISMATCH);
    }

    @Test
    void typesWritesItsResultInTheContract() {
        assertTrue(result("types", "\"gate\": \"types\""), MISMATCH);
    }

    @Test
    void biomeWritesItsResultInTheContract() {
        assertTrue(result("biome", "\"gate\": \"biome\""), MISMATCH);
    }

    @Test
    void oxlintWritesItsResultInTheContract() {
        assertTrue(result("oxlint", "\"gate\": \"oxlint\""), MISMATCH);
    }

    @Test
    void eslintWritesItsResultInTheContract() {
        assertTrue(result("eslint", "\"gate\": \"eslint\""), MISMATCH);
    }

    @Test
    void sourceRulesWritesItsResultInTheContract() {
        assertTrue(result("source-rules", "\"gate\": \"source-rules\""), MISMATCH);
    }

    @Test
    void configReferencesWritesItsResultInTheContract() {
        assertTrue(result("config-refs", "\"gate\": \"config-refs\""), MISMATCH);
    }

    @Test
    void javascriptAllowlistWritesItsResultInTheContract() {
        assertTrue(result("javascript-allowlist", "\"gate\": \"javascript-allowlist\""), MISMATCH);
    }

    @Test
    void archWritesItsResultInTheContract() {
        assertTrue(result("arch", "\"gate\": \"arch\""), MISMATCH);
    }

    @Test
    void typeCoverageWritesItsResultInTheContract() {
        assertTrue(result("type-coverage", "\"gate\": \"type-coverage\""), MISMATCH);
    }

    @Test
    void knipWritesItsResultInTheContract() {
        assertTrue(result("knip", "\"gate\": \"knip\""), MISMATCH);
    }

    @Test
    void testsWritesItsResultInTheContract() {
        assertTrue(result("tests", "\"gate\": \"tests\""), MISMATCH);
    }

    @Test
    void installScriptsWritesItsResultInTheContract() {
        assertTrue(result("install-scripts", "\"gate\": \"install-scripts\""), MISMATCH);
    }

    @Test
    void releaseAgeWritesItsResultInTheContract() {
        assertTrue(result("release-age", "\"gate\": \"release-age\""), MISMATCH);
    }

    @Test
    void npmInventoryWritesItsResultInTheContract() {
        assertTrue(result("npm-inventory", "\"gate\": \"npm-inventory\""), MISMATCH);
    }

    @Test
    void cssWritesNotApplicableInTheContract() {
        assertTrue(result("css", NOT_APPLICABLE), MISMATCH);
    }

    @Test
    void tailwindTokensWritesNotApplicableInTheContract() {
        assertTrue(result("tailwind-tokens", NOT_APPLICABLE), MISMATCH);
    }

    @Test
    void generatedWritesNotApplicableInTheContract() {
        assertTrue(result("generated", NOT_APPLICABLE), MISMATCH);
    }

    private static boolean result(String gate, String pattern) {
        return NodeLibraryFixtures.cleanFiles().fileMatches("target/airness/node/module/" + gate + ".json", pattern);
    }
}
