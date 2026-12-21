package eu.ciechanowiec.airness.it.node;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.SpringFixtures;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("node")
@ResourceLock("node")
class WebInterfaceRequirementTest {

    @Test
    void aServiceThatServesNoMarkupPassesValidate() {
        assertEquals(0, Run.SERVICE.status(), Run.SERVICE::toString);
    }

    @Test
    void aServiceWithoutMarkupIsLegitimatelyNotApplicable() {
        assertTrue(Run.SERVICE.matches("Web interface: not applicable, as it serves no markup"), Run.SERVICE::toString);
    }

    @Test
    void anHtmlApplicationWithoutABrowserIntegrationFails() {
        assertEquals(1, Run.UNWIRED.status(), Run.UNWIRED::toString);
    }

    @Test
    void theFailureNamesTheEvidenceAndTheLaunchContract() {
        assertTrue(
            Run.UNWIRED.matches(
                "serves HTML [(]src/main/java/org/sample/Pages[.]java declares a @Controller[)]"
                    + ".*AIRNESS_APPLICATION_ARTIFACT"
            ),
            Run.UNWIRED::toString
        );
    }

    /**
     * The Spring Boot application, its validate run as a service, and its validate run once it renders a page, run
     * once, when the first test reaches them.
     */
    private static final class Run {

        private static final String PAGES = """
            package org.sample;

            import org.springframework.stereotype.Controller;
            import org.springframework.web.bind.annotation.GetMapping;

            /**
             * The pages the application renders.
             */
            @Controller
            public final class Pages {

                /**
                 * Renders the home page.
                 *
                 * @return the view
                 */
                @GetMapping("/")
                public String home() {
                    return "home";
                }
            }
            """;

        private static final Consumer APPLICATION = SpringFixtures.application(
            "frontend-web", "frontend_web_assets"
        );
        private static final Execution SERVICE = APPLICATION.maven("frontend_service", "validate");
        private static final Execution UNWIRED = APPLICATION.write("src/main/java/org/sample/Pages.java", PAGES)
            .git("add", "--all").maven("frontend_web_unwired", "validate");
    }
}
