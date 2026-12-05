package eu.ciechanowiec.airness.spring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.Justification;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.access.prepost.PostFilter;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.access.prepost.PreFilter;
import org.springframework.security.authorization.AuthenticatedAuthorizationManager;
import org.springframework.security.authorization.SingleResultAuthorizationManager;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.security.web.access.intercept.RequestMatcherDelegatingAuthorizationManager;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.AnyRequestMatcher;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.support.GenericWebApplicationContext;

/**
 * Which handlers this evidence asks about at all. A guard written beside the handler moves the decision
 * off the chain, a handler the application did not declare belongs to the rules written about it, and a
 * context that is not active is not one that can be asked.
 */
@Justification(
    "Spring and the evidence reach these fixtures by reflection, so a private nested fixture leaves its methods"
        + " unused to the compiler, and the package of the tests has no room for them as files of their own."
)
@SuppressWarnings("PackageVisibleInnerClass")
class SpringOpenEndpointsScopeTest {

    private static GenericWebApplicationContext admitting(Class<?> endpoints) {
        return SpringEndpointFixtures.context(SpringEndpointFixtures.admitting(), endpoints);
    }

    private static List<String> reached(GenericWebApplicationContext context) {
        return SpringOpenEndpoints.reached(context, Set.of(SpringEndpointFixtures.ROOT));
    }

    private static FilterChainProxy webhooks() {
        return SpringEndpointFixtures.proxy(
            RequestMatcherDelegatingAuthorizationManager.builder().add(
                PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/webhooks/**"),
                SingleResultAuthorizationManager.permitAll()
            ).add(AnyRequestMatcher.INSTANCE, AuthenticatedAuthorizationManager.authenticated())
                .build()
        );
    }

    @Test
    void collectionFiltersDoNotExemptPublicEndpoints() {
        try (
            GenericWebApplicationContext context = SpringEndpointFixtures.context(
                SpringEndpointFixtures.proxy(
                    RequestMatcherDelegatingAuthorizationManager.builder().add(
                        PathPatternRequestMatcher.withDefaults().matcher("/records/**"),
                        SingleResultAuthorizationManager.permitAll()
                    ).add(AnyRequestMatcher.INSTANCE, AuthenticatedAuthorizationManager.authenticated())
                        .build()
                ), FilteredEndpoints.class
            )
        ) {
            assertEquals(List.of("open GET /records/post", "open POST /records/pre"), reached(context));
        }
    }

    @Test
    void passesOverAHandlerAMethodSecurityAnnotationGuards() {
        try (GenericWebApplicationContext context = admitting(Guarded.class)) {
            assertTrue(
                reached(context).isEmpty(),
                "a guarded handler is decided after the chain, so the chain says nothing about it"
            );
        }
    }

    @Test
    void passesOverAHandlerWhoseTypeAMethodSecurityAnnotationGuards() {
        try (GenericWebApplicationContext context = admitting(GuardedType.class)) {
            assertTrue(
                reached(context).isEmpty(),
                "a guard written once on the type governs every handler the type declares"
            );
        }
    }

    @Test
    void passesOverAHandlerOutsideTheDeclaredPackageRoot() {
        try (GenericWebApplicationContext context = admitting(Endpoints.class)) {
            assertTrue(
                SpringOpenEndpoints.reached(context, Set.of("com.example")).isEmpty(),
                "a mapping the application did not declare belongs to the rules written about it"
            );
        }
    }

    @Test
    void readsAMappingThatRestrictsItselfToNoMethod() {
        try (GenericWebApplicationContext context = admitting(Any.class)) {
            assertEquals(
                List.of("open GET /any"), reached(context),
                "a mapping open to every method is recorded once, under the one a caller would try first"
            );
        }
    }

    @Test
    void readsAMappingThatRestrictsItselfToNoMethodByEveryMethodACallerCanSend() {
        try (GenericWebApplicationContext context = SpringEndpointFixtures.context(webhooks(), Webhook.class)) {
            assertEquals(
                List.of("open POST /webhooks/payment"), reached(context),
                "a mapping restricted to no method is open by the one method the chain admits a stranger by"
            );
        }
    }

    @Test
    void passesOverAMappingThatRestrictsItselfToNoMethodTheChainAdmitsByNone() {
        try (
            GenericWebApplicationContext context = SpringEndpointFixtures.context(
                SpringEndpointFixtures.deciding(), Webhook.class
            )
        ) {
            assertTrue(reached(context).isEmpty(), "a mapping no method of which is admitted is not open");
        }
    }

    @Test
    void reportsNothingForAContextThatWasNeverRefreshed() {
        try (
            GenericWebApplicationContext context = new GenericWebApplicationContext(new MockServletContext())
        ) {
            assertTrue(reached(context).isEmpty(), "a context that is not active is not one this can ask");
        }
    }

    /**
     * A handler restricting itself to no HTTP method, which is what registers a mapping the chain has to be
     * read against for every method a caller can send, and recorded once under the first of them the chain
     * admits. It answers the address it was reached at, which no request ever asks for.
     */
    @RestController
    static final class Any {

        @RequestMapping("/any")
        String any(HttpServletRequest request) {
            return request.getRequestURI();
        }
    }

    /**
     * Collection filters with and without a separate authorization decision.
     */
    @RestController
    static final class FilteredEndpoints {

        @GetMapping("/records/post")
        @PostFilter("true")
        List<String> filteredOutput() {
            return List.of("record");
        }

        @PostMapping("/records/pre")
        @PreFilter("true")
        List<String> filteredInput(List<String> records) {
            return records;
        }

        @GetMapping("/records/guarded")
        @PreAuthorize("isAuthenticated()")
        @PostFilter("true")
        List<String> guardedOutput() {
            return List.of("record");
        }
    }

    /**
     * A type whose annotation guards every handler it declares. The handler answers nothing, because no
     * request is ever put to it.
     */
    @RestController
    @PreAuthorize("hasRole('ADMIN')")
    static final class GuardedType {

        @GetMapping("/typed")
        String typed(HttpServletRequest request) {
            return request.getRequestURI();
        }
    }

    /**
     * A handler restricting itself to no HTTP method behind a chain that admits a caller by only one method
     * other than the one a caller would try first. It answers the address it was reached at, which no request
     * ever asks for.
     */
    @RestController
    static final class Webhook {

        @RequestMapping("/webhooks/payment")
        String payment(HttpServletRequest request) {
            return request.getRequestURI();
        }
    }
}
