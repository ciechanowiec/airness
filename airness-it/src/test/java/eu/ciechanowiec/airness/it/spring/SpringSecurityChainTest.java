package eu.ciechanowiec.airness.it.spring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.SpringFixtures;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("spring")
@ResourceLock("spring")
class SpringSecurityChainTest {

    private static final String ORDERS = "/api/orders";
    private static final String MAIN = "src/main/java/org/sample/";
    private static final String SECURITY = MAIN + "Security.java";
    private static final String PLACEMENTS_SOURCE = MAIN + "Placements.java";

    private static final String PLACEMENTS = """
        package org.sample;

        import org.springframework.web.bind.annotation.PostMapping;
        import org.springframework.web.bind.annotation.RestController;

        /**
         * The orders this application takes.
         */
        @RestController
        public final class Placements {

            /**
             * Takes one order.
             *
             * @return what was taken
             */
            @PostMapping("/api/orders")
            public String place() {
                return "{}";
            }
        }
        """;

    private static final String METHOD_CHAIN = """
        package org.sample;

        import org.springframework.context.annotation.Bean;
        import org.springframework.context.annotation.Configuration;
        import org.springframework.http.HttpMethod;
        import org.springframework.security.config.annotation.web.builders.HttpSecurity;
        import org.springframework.security.web.SecurityFilterChain;

        /**
         * What this application asks of a caller.
         */
        @Configuration(proxyBeanMethods = false)
        public final class Security {

            /**
             * Builds the chain every request is decided by.
             *
             * @param http the chain under construction
             * @return the built chain
             * @throws Exception when the chain cannot be built
             */
            @Bean
            SecurityFilterChain chain(HttpSecurity http) throws Exception {
                return http.authorizeHttpRequests(
                    registry -> registry.requestMatchers(HttpMethod.GET, "/api/orders").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/orders").permitAll()
                        .requestMatchers("/error").permitAll()
                        .anyRequest().authenticated()
                ).build();
            }
        }
        """;

    private static final String REFUSING_CHAIN = """
        package org.sample;

        import org.springframework.context.annotation.Bean;
        import org.springframework.context.annotation.Configuration;
        import org.springframework.security.config.annotation.web.builders.HttpSecurity;
        import org.springframework.security.web.SecurityFilterChain;

        /**
         * What this application asks of a caller.
         */
        @Configuration(proxyBeanMethods = false)
        public final class Security {

            /**
             * Builds the chain every request is decided by.
             *
             * @param http the chain under construction
             * @return the built chain
             * @throws Exception when the chain cannot be built
             */
            @Bean
            SecurityFilterChain chain(HttpSecurity http) throws Exception {
                return http.authorizeHttpRequests(
                    registry -> registry.requestMatchers("/api/orders").permitAll()
                        .anyRequest().authenticated()
                ).build();
            }
        }
        """;

    @Test
    void anEndpointOnlyAPrefixAdmitsFailsTheContextGoal() {
        assertEquals(1, Run.OPEN_PREFIX.status(), Run.OPEN_PREFIX::toString);
    }

    @Test
    void theOffenceNamesTheMappingTheChainLetThrough() {
        assertTrue(
            Run.OPEN_PREFIX.matches(
                "GET /api/orders: the security chain let an unauthenticated request reach this mapping"
            ),
            Run.OPEN_PREFIX::toString
        );
    }

    @Test
    void theOffenceNamesThePatternTheProjectWouldDeclare() {
        assertTrue(
            Run.OPEN_PREFIX.matches("requestMatchers\\(\"/api/orders\"\\).permitAll\\(\\)"), Run.OPEN_PREFIX::toString
        );
    }

    @Test
    void aMatcherNamingNoMethodOverTwoMappingsFailsTheContextGoal() {
        assertEquals(1, Run.OPEN_BARE.status(), Run.OPEN_BARE::toString);
    }

    @Test
    void theOffenceNamesTheMappingTheMatcherNeverRead() {
        assertTrue(
            Run.OPEN_BARE.matches(
                "POST /api/orders: the security chain let an unauthenticated request reach this mapping"
            ),
            Run.OPEN_BARE::toString
        );
    }

    @Test
    void theOffenceNamesTheMatcherThatWouldDeclareThatMethod() {
        assertTrue(
            Run.OPEN_BARE.matches("requestMatchers\\(HttpMethod.POST, \"/api/orders\"\\).permitAll\\(\\)"),
            Run.OPEN_BARE::toString
        );
    }

    @Test
    void aMatcherPerMethodOverTwoMappingsPassesTheContextGoal() {
        assertEquals(0, Run.OPEN_METHODS.status(), Run.OPEN_METHODS::toString);
    }

    @Test
    void aChainThatRefusesTheErrorAddressFailsTheContextGoal() {
        assertEquals(1, Run.REFUSALS.status(), Run.REFUSALS::toString);
    }

    @Test
    void theOffenceNamesTheDispatchARefusalArrivesOn() {
        assertTrue(Run.REFUSALS.matches("a second dispatch of the same request, to /error"), Run.REFUSALS::toString);
    }

    @Test
    void theOffenceNamesTheMatcherThatWouldDrawTheRefusal() {
        assertTrue(Run.REFUSALS.matches("requestMatchers\\(\"/error\"\\).permitAll\\(\\)"), Run.REFUSALS::toString);
    }

    /**
     * The context goal over copies of the spring consumer with a web module, run once, when the first test reaches
     * them: one whose chain opens a prefix rather than the pattern it maps, one whose single matcher opens a path the
     * module maps under two methods, the repair with a matcher per method, and one whose chain refuses the error
     * address. The goal is invoked after the test phase, because the module adds production classes no consumer test
     * covers, and the coverage gate would stop a verification before the evidence goal ran.
     */
    private static final class Run {

        private static final Execution OPEN_PREFIX = context(
            SpringFixtures.webModule(SpringBuildFixtures.copy("spring-open-prefix"), "/api/**"),
            "spring_open_prefix"
        );
        private static final Execution OPEN_BARE = context(
            SpringFixtures.webModule(SpringBuildFixtures.copy("spring-open-bare"), ORDERS)
                .write(PLACEMENTS_SOURCE, PLACEMENTS),
            "spring_open_bare"
        );
        private static final Execution OPEN_METHODS = context(
            SpringFixtures.webModule(SpringBuildFixtures.copy("spring-open-methods"), ORDERS)
                .write(PLACEMENTS_SOURCE, PLACEMENTS).write(SECURITY, METHOD_CHAIN),
            "spring_open_methods"
        );
        private static final Execution REFUSALS = context(
            SpringFixtures.webModule(SpringBuildFixtures.copy("spring-refusals"), ORDERS)
                .write(SECURITY, REFUSING_CHAIN),
            "spring_refusals"
        );

        private static Execution context(Consumer consumer, String id) {
            return consumer.git("add", "--all").maven(id, "clean", "test", "airness:spring-context");
        }
    }
}
