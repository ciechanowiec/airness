package eu.ciechanowiec.airness.it.browser;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.ConsumerSteps;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.Harness;
import eu.ciechanowiec.airness.it.JsonText;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("browser")
@ResourceLock("browser")
class JavaWebSweepTest {

    private static final String ABOUT_PAGE = "/about";

    @Test
    void uncoveredInventoryRoutesFailTheSweep() {
        assertEquals(1, Run.UNCOVERED.status(), Run.UNCOVERED::toString);
    }

    @Test
    void theSweepStartsThePackagedJavaApplication() {
        assertTrue(Run.UNCOVERED.matches("\\[airness-sweep\\]"), Run.UNCOVERED::toString);
    }

    @Test
    void discoveryRequestsARouteNoPageLinksToFromTheInventory() {
        assertFalse(Run.UNCOVERED.matches("Pages#hidden \\[route-unswept\\]"), Run.UNCOVERED::toString);
    }

    @Test
    void theCoverageSummaryNamesTheRouteDiscoveryRequestedFromTheInventory() {
        assertTrue(
            ConsumerSteps.anyLineMatches(Run.COVERAGE, "^  seeded: /hidden$"),
            () -> Run.COVERAGE_FILE + " did not match /^  seeded: \\/hidden$/: " + Run.COVERAGE
        );
    }

    @Test
    void aProtectedRouteAnsweredByTheSignInPageIsNotCovered() {
        assertTrue(Run.UNCOVERED.matches("Pages#account \\[route-unswept\\]"), Run.UNCOVERED::toString);
    }

    @Test
    void theHtmxFragmentIsNotRequestedAgainAsAPage() {
        assertTrue(
            Run.COVERAGE.isPresent() && !ConsumerSteps.anyLineMatches(Run.COVERAGE, "seeded: /fragment/row"),
            () -> Run.COVERAGE_FILE + " is missing or matched /seeded: \\/fragment\\/row/: " + Run.COVERAGE
        );
    }

    @Test
    void aJsonEndpointIsNotAnHtmlRoute() {
        assertFalse(Run.UNCOVERED.matches("route-unswept.*/api/status"), Run.UNCOVERED::toString);
    }

    @Test
    void anHtmxFragmentTheHomePageRequestsIsCovered() {
        assertFalse(Run.UNCOVERED.matches("route-unswept.*/fragment/row"), Run.UNCOVERED::toString);
    }

    @Test
    void aParameterThatFailsTheApplicationFailsTheSweep() {
        assertTrue(
            Run.UNCOVERED.matches("\\[input-fault\\] /about .*page.* with a single quote is answered 500"),
            Run.UNCOVERED::toString
        );
    }

    @Test
    void theScriptGatesDoNotApplyToAProjectWithNoScript() {
        assertTrue(Run.UNCOVERED.matches("types.*not applicable|not applicable.*types"), Run.UNCOVERED::toString);
    }

    @Test
    void aPageThatEndsTheSessionOnAGetFailsTheSweep() {
        assertEquals(1, Run.SESSION_ENDED.status(), Run.SESSION_ENDED::toString);
    }

    @Test
    void theSignedInCrawlNamesThePageThatEndedItsSession() {
        assertTrue(
            Run.SESSION_ENDED.matches("signed in: visiting /bye ended the signed-in session"),
            Run.SESSION_ENDED::toString
        );
    }

    @Test
    void aCssOnlyThymeleafApplicationRefusingInlineStylePassesTheSharedSweep() {
        assertEquals(0, Run.COVERED.status(), Run.COVERED::toString);
    }

    @Test
    void aServerHoldingTheDeclaredPortLeavesTheRunOnAPortOfItsOwn() {
        assertFalse(
            Run.COVERED.matches("browser endpoint is not free|in use; stop the existing server"),
            Run.COVERED::toString
        );
    }

    @Test
    void biomeLeavesTheThymeleafTemplatesToTheTemplateChecks() {
        assertFalse(Run.COVERED.matches("useValidAnchor|noLabelWithoutControl"), Run.COVERED::toString);
    }

    @Test
    void theHtmxFragmentIsRecordedAsFragmentCoverageApartFromSweptPages() {
        List<String> fragments = JsonText.texts(discovery("").path("fragmentRoutes"));
        assertTrue(fragments.contains("/fragment/row"), fragments::toString);
    }

    @Test
    void theSignedInVisitJudgesTheProtectedPageAndLeavesTheUnchangedPublicPages() {
        JsonNode signedIn = discovery("/signed-in");
        List<String> visited = JsonText.texts(signedIn.path("visitedRoutes"));
        List<String> judged = JsonText.texts(signedIn.path("locations"));
        assertAll(
            () -> assertTrue(visited.containsAll(List.of("/account", ABOUT_PAGE)), visited::toString),
            () -> assertEquals("/account", signedIn.path("probeRoute").asText(), "the page that proved the session"),
            () -> assertFalse(judged.contains(ABOUT_PAGE), judged::toString)
        );
    }

    // What the last sweep discovered, as a stranger or in the named visit.
    private static JsonNode discovery(String visit) {
        return JsonText.read(
            Run.CONSUMER.read(Run.SWEEP + visit + "/discovery.json")
                .orElseThrow(() -> new AssertionError(Run.COVERED.toString()))
        );
    }

    /**
     * The sweeps every test reads, each on what the one before it left, run once and in this order when the first
     * test reaches them: the application as written, whose inventory holds routes no page links to and which fails on
     * a page number that is none, then signed in through the stand-in provider, with links to the unlinked pages and
     * the first page shown for such a number, whose account page ends the session on a GET,
     * and last with that page declared out of scope while another listener holds the declared port.
     */
    private static final class Run {

        private static final Duration STOP = Duration.ofSeconds(30);
        private static final String SWEEP = "node_modules/.airness/e2e/test-results/airness-sweep";
        private static final String COVERAGE_FILE = SWEEP + "/coverage.txt";
        private static final String HOME = "src/main/resources/templates/home.html";

        private static final String PAGES = "src/main/java/org/sample/Pages.java";
        private static final String NUMBER = "Integer.parseInt(page)";
        private static final String CHECKED = "page.matches(\"[0-9]{1,9}\") ? " + NUMBER + " : 1";

        // The links are added at the indentation the markup formatter gave their sibling.
        private static final String ABOUT = "(?m)^( *)(<li><a th:href=\"@\\{/about}\">About</a></li>)$";
        private static final String LINKED = """
            $0
            $1<li><a th:href="@{/hidden}">Hidden</a></li>
            $1<li><a th:href="@{/login}">Sign in</a></li>\
            """;

        private static final Consumer CONSUMER = JavaWebFixtures.application();
        private static final Execution UNCOVERED = sweep("java_web_uncovered");
        private static final Optional<String> COVERAGE = CONSUMER.read(COVERAGE_FILE);
        private static final List<Execution> SIGNED_IN_SWEEPS = signedIn();
        private static final Execution SESSION_ENDED = SIGNED_IN_SWEEPS.getFirst();
        private static final Execution COVERED = SIGNED_IN_SWEEPS.getLast();

        // Extended binds the history and secret checks and the vulnerability scan to package, which this case does not
        // need, so it stops at prepare-package and packs the artifact with the two goals package would have run. Both
        // are in the same invocation as the sweep, which is what lets the e2e gate hand the sweep the artifact this
        // build packaged.
        // The static node gates are the ones a CSS-only tooling project answers.
        private static Execution sweep(String id) {
            return CONSUMER.maven(
                id, "-Pextended,delta", "clean", "prepare-package", "jar:jar",
                "spring-boot:repackage@repackage-application", "airness:node-gate@node-gate-types",
                "airness:node-gate@node-gate-biome", "airness:node-gate@node-gate-eslint",
                "airness:node-gate@node-gate-knip", "airness:node-gate@node-gate-css", "airness:node-gate@node-gate-e2e"
            );
        }

        // The sweep that ends at the page signing out, then the one that declares that page out of scope, both
        // served against the stand-in identity provider, which is stopped once both are over.
        @SneakyThrows
        private static List<Execution> signedIn() {
            CONSUMER.edit(HOME, home -> home.replaceFirst(ABOUT, LINKED))
                .edit(PAGES, pages -> pages.replace(NUMBER, CHECKED))
                .copyFrom(Harness.fixture("java-web/signed-in"), ".")
                .commit(
                    "test(it): visit the Thymeleaf application signed in",
                    "The unlinked pages gain links, a page number is checked, and a setup hands the sweep a session."
                );
            Process provider = provider();
            try {
                Execution ended = sweep("java_web_session_ended");
                skipTheSignOut();
                return List.of(ended, sweptWithThePortHeld());
            } finally {
                stop(provider);
            }
        }

        private static void skipTheSignOut() {
            CONSUMER.editJson("package.json", Run::withoutTheSignOut).commit(
                "test(it): cover every route of the Thymeleaf application",
                "The page that ends the session is declared out of scope with its reason."
            );
        }

        private static ObjectNode withoutTheSignOut(ObjectNode manifest) {
            manifest.withObjectProperty("airness").putArray("accessibilitySkipRoutes").addObject()
                .put("pattern", "/bye")
                .put("reason", "the fixture ends the session on a GET to prove the sweep stops there");
            return manifest;
        }

        // The declared port is held by another listener for the whole run, as a developer's server or another
        // verification would hold it: the sweep serves the application on a port of its own run instead.
        @SneakyThrows
        private static Execution sweptWithThePortHeld() {
            try (ServerSocket holder = new ServerSocket()) {
                holder.setReuseAddress(false);
                holder.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), JavaWebFixtures.serverPort()));
                return sweep("java_web_covered");
            }
        }

        // The identity provider the application signs in through, standing in for a real one: it sends the browser
        // straight back with a code, redeems the code for an ID token naming the visitor, signed with a key of its
        // own run, and publishes that key. It lives in the scratch directory, outside any governed tree, and serves
        // the port the serve script names.
        @SneakyThrows
        private static Process provider() {
            Path script = Files.copy(
                Harness.fixture("java-web/java-web-provider.mjs"), Harness.scratch().resolve("java-web-provider.mjs"),
                StandardCopyOption.REPLACE_EXISTING
            );
            return new ProcessBuilder(
                Harness.onPath("node").toString(), script.toString(), String.valueOf(JavaWebFixtures.providerPort())
            ).redirectErrorStream(true).redirectOutput(Harness.scratch().resolve("java-web-provider.log").toFile())
                .start();
        }

        @SneakyThrows
        private static void stop(Process process) {
            process.destroy();
            if (!process.waitFor(STOP)) {
                process.destroyForcibly();
                process.waitFor();
            }
        }
    }
}
