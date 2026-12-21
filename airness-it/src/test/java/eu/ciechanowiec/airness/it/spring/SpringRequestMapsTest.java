package eu.ciechanowiec.airness.it.spring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.Harness;
import eu.ciechanowiec.airness.it.SpringFixtures;
import java.nio.file.Files;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("spring")
@ResourceLock("spring")
class SpringRequestMapsTest {

    private static final String MAIN = "src/main/java/org/sample/";
    private static final String CLEAN = "clean";
    private static final String STAGE = "add";
    private static final String EVERYTHING = "--all";

    private static final String SCALAR_PARAMETERS = """
        package org.sample;

        import org.springframework.web.bind.annotation.GetMapping;
        import org.springframework.web.bind.annotation.RequestParam;
        import org.springframework.web.bind.annotation.RestController;

        /**
         * An individual parameter that still owes an explicit request contract.
         */
        @RestController
        public final class Parameters {

            /**
             * Echoes the individual value.
             *
             * @param value the individual request value
             * @return the supplied value
             */
            @GetMapping("/parameters")
            public String all(@RequestParam String value) {
                return value;
            }
        }
        """;

    @Test
    void anEndpointWhosePatternTheChainNamesPassesTheContextGoal() {
        assertEquals(0, Run.OPEN_NAMED.status(), Run.OPEN_NAMED::toString);
    }

    @Test
    void wholeRequestMapsPassInstalledParentVerification() {
        assertEquals(0, Run.MAPS.status(), Run.MAPS::toString);
    }

    @Test
    void theRealHttpRequestMapCasesAllExecute() {
        assertTrue(
            Run.MAPS.matches("Tests run: 6, Failures: 0, Errors: 0, Skipped: 0.*RequestMapsTest"), Run.MAPS::toString
        );
    }

    @Test
    void wholeRequestMapsReachACompleteConsumerVerdict() {
        assertTrue(Run.MAPS.matches("BUILD SUCCESS"), Run.MAPS::toString);
    }

    @Test
    void individualRequestValuesStillFailWithoutAContract() {
        assertEquals(1, Run.SCALAR.status(), Run.SCALAR::toString);
    }

    @Test
    void individualValuesStillRequireAName() {
        assertTrue(Run.SCALAR.matches("AirnessSpringWebParameterIsNamed"), Run.SCALAR::toString);
    }

    @Test
    void individualValuesStillRequireRequiredness() {
        assertTrue(Run.SCALAR.matches("AirnessSpringWebParameterDeclaresRequiredness"), Run.SCALAR::toString);
    }

    /**
     * The builds every test reads, run once, in order, when the first test reaches them: a copy of the spring
     * consumer with a web module whose chain names the pattern it opens, then a copy of that one whose controller
     * binds whole-request maps and is verified with real HTTP requests, then a copy of that one whose controller
     * binds an individual value without a request contract.
     */
    private static final class Run {

        private static final Consumer OPEN_NAMED_CONSUMER = SpringFixtures.webModule(
            SpringBuildFixtures.copy("spring-open-named"), "/api/orders"
        ).git(STAGE, EVERYTHING);
        // The goal is invoked after the test phase rather than reached through verify, because the module adds
        // production classes no consumer test covers, and the coverage gate would stop the build first.
        private static final Execution OPEN_NAMED = OPEN_NAMED_CONSUMER.maven(
            "spring_open_named", CLEAN, "test", "airness:spring-context"
        );
        private static final Consumer MAP_CONSUMER = mapConsumer();
        private static final Execution MAPS = MAP_CONSUMER.maven("request_map_verify", CLEAN, "verify");
        private static final Execution SCALAR = Consumer.empty("request-scalar-app")
            .copyFrom(MAP_CONSUMER.directory(), ".").write(MAIN + "Parameters.java", SCALAR_PARAMETERS)
            .maven("request_scalar_contract", "checkstyle:check");

        // The generated layout is normalized through the installed formatter before it is verified.
        @SneakyThrows
        private static Consumer mapConsumer() {
            Consumer maps = Consumer.empty("request-map-app").copyFrom(OPEN_NAMED_CONSUMER.directory(), ".");
            Files.delete(maps.directory().resolve(MAIN + "Orders.java"));
            return maps.copyFrom(Harness.fixture("spring/request-maps/Parameters.java"), MAIN + "Parameters.java")
                .copyFrom(Harness.fixture("spring/request-maps/Security.java"), MAIN + "Security.java")
                .copyFrom(
                    Harness.fixture("spring/request-maps/RequestMapsTest.java"),
                    "src/test/java/org/sample/RequestMapsTest.java"
                ).prepare("request_map_format", "process-resources", "-Pformat").git(STAGE, EVERYTHING);
        }
    }
}
