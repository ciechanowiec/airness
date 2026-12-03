package eu.ciechanowiec.airness.spring;

import static org.junit.jupiter.api.Assertions.assertEquals;

import jakarta.servlet.Filter;
import java.util.List;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.DefaultSecurityFilterChain;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;
import org.springframework.security.web.util.matcher.AnyRequestMatcher;

class SpringSignInTest {

    private static final List<String> SOURCES = List.of("com.example.Application", "com.example.Second");

    @Test
    void recordsEachWayTheContextSignsPeopleInForEachSource() {
        try (ConfigurableApplicationContext context = signingIn(true)) {
            assertEquals(
                List.of(
                    "native-sign-in\tcom.example.Application\tuser-details-service=users",
                    "native-sign-in\tcom.example.Application\tform-login",
                    "native-sign-in\tcom.example.Application\thttp-basic",
                    "native-sign-in\tcom.example.Second\tuser-details-service=users",
                    "native-sign-in\tcom.example.Second\tform-login",
                    "native-sign-in\tcom.example.Second\thttp-basic"
                ),
                SpringSignIn.evidence(context, SOURCES),
                "the user-details service and both sign-in filters of the chain are recorded for every source"
            );
        }
    }

    @Test
    void recordsNothingForAContextThatSignsNobodyIn() {
        try (ConfigurableApplicationContext context = signingIn(false)) {
            assertEquals(
                List.of(),
                SpringSignIn.evidence(context, SOURCES),
                "a chain without a sign-in filter and a context without a user-details service record nothing"
            );
        }
    }

    @Test
    void recordsNothingForAContextThatIsNotActive() {
        try (ConfigurableApplicationContext context = new GenericApplicationContext()) {
            assertEquals(List.of(), SpringSignIn.evidence(context, SOURCES), "an inactive context holds no bean");
        }
    }

    /**
     * A ready context with a security chain, which signs people in with form login and HTTP Basic against the
     * user-details service beside it where it is native, and holds an authorization filter alone where it is not.
     */
    private static ConfigurableApplicationContext signingIn(boolean natively) {
        GenericApplicationContext context = new GenericApplicationContext();
        AuthorizationFilter authorization = new AuthorizationFilter((_, _) -> new AuthorizationDecision(false));
        List<Filter> filters = natively
            ? List.of(
                new UsernamePasswordAuthenticationFilter(),
                new BasicAuthenticationFilter(authentication -> authentication),
                authorization
            )
            : List.of(authorization);
        context.registerBean(
            "chain", SecurityFilterChain.class,
            () -> new DefaultSecurityFilterChain(AnyRequestMatcher.INSTANCE, filters)
        );
        if (natively) {
            context.registerBean(
                "users", InMemoryUserDetailsManager.class, () -> new InMemoryUserDetailsManager(new Properties())
            );
        }
        context.refresh();
        return context;
    }
}
