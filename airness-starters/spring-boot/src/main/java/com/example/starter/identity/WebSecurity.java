package com.example.starter.identity;

import com.example.starter.language.LanguagePages;
import com.example.starter.web.PageModel;
import lombok.SneakyThrows;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AccountStatusUserDetailsChecker;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.core.session.SessionRegistryImpl;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;
import org.springframework.security.web.session.HttpSessionEventPublisher;
import org.springframework.security.web.util.matcher.AnyRequestMatcher;

/**
 * Who may reach the application, and what a caller may reach without saying who they are.
 *
 * <p>Every public address is named one at a time, with its method, and the last word is that anything
 * else needs somebody signed in, because a chain whose last word is weaker makes every line above it
 * decorative. Which role may do what is not decided here: it is stated on the application layer, where
 * the same rule covers a hidden button and a request that was made anyway.
 *
 * <p>Every sign-in is written into a session registry, which is what lets stopping an account end the
 * sessions it is signed in under at once. A session lapses after the idle time the configuration
 * declares, and signing out ends it.
 *
 * <p>The application is reached over HTTPS alone. Every response tells the browser so for two years, and the
 * configuration marks the session cookie Secure, so neither a first request typed without a scheme nor a link
 * to plain HTTP carries the session in the clear.
 */
@Configuration(proxyBeanMethods = false)
@EnableWebSecurity
@EnableMethodSecurity(prePostEnabled = true)
public final class WebSecurity {

    // Everything the pages use is served by this application, so every kind of resource is held to this
    // origin. A script or a style written inline is refused, which is why the templates carry no code.
    // Forms post only here, and nothing may frame a page.
    static final String CONTENT_POLICY
        = "default-src 'self'; base-uri 'self'; form-action 'self'; frame-ancestors 'none'; object-src 'none'";

    private static final String REFUSED = LoginPages.LOGIN + "?failed=true";

    private static final String ENDED = LoginPages.LOGIN + "?ended=true";

    // Where the container sends a request that ended in a failure, which is a dispatch of its own that
    // this chain covers too. It is open, so a reader who has not signed in is shown the failure rather
    // than the sign-in form, and it discloses a status and nothing else.
    private static final String FAILURE = "/error";

    private static final String HEALTH = "/actuator/health";

    // BCrypt without an argument hashes at the work factor chosen for the hardware of 2011. Twelve is
    // roughly a quarter of a second today: slow to attack, quick enough that the form answers at once.
    private static final int WORK_FACTOR = 12;

    private static final int UNLIMITED = -1;

    // Two years, in seconds. The header is written on every response, where the framework's default writes it
    // on a secure request alone: behind the proxy that terminates TLS for a deployment the application sees
    // plain HTTP and would never send it, and a browser ignores the header on a plain HTTP response, so a
    // developer's machine is held to nothing by it.
    private static final long TRANSPORT_SECURITY = 63_072_000L;

    /**
     * Answers the chain every request passes through.
     *
     * @param http     the chain under construction, which the container supplies
     * @param registry the sessions of the application, by the account each is signed in under
     * @return the chain that leaves the public addresses open and needs a signed-in reader for the rest
     */
    @Bean
    @SneakyThrows
    SecurityFilterChain chain(HttpSecurity http, SessionRegistry registry) {
        return http.authorizeHttpRequests(
                requests -> requests
                    // The icon is linked under a name that carries the hash of its content, and a browser asks for
                    // it before anybody signs in. Left closed, that request would be the page a sign-in returns to.
                    .requestMatchers("/css/**", "/js/**", "/icons/**", "/images/**", "/favicon.svg", "/favicon-*.svg")
                    .permitAll()
                    .requestMatchers(HttpMethod.GET, PageModel.HOME).permitAll()
                    .requestMatchers(HttpMethod.GET, LoginPages.LOGIN).permitAll()
                    .requestMatchers(HttpMethod.POST, LanguagePages.LANGUAGE).permitAll()
                    .requestMatchers(HttpMethod.GET, FAILURE).permitAll()
                    .requestMatchers(HttpMethod.POST, FAILURE).permitAll()
                    .requestMatchers(HttpMethod.GET, HEALTH).permitAll()
                    .anyRequest().authenticated()
            ).formLogin(
                form -> form.loginPage(LoginPages.LOGIN)
                    .failureUrl(REFUSED)
                    .defaultSuccessUrl(PageModel.HOME)
            ).logout(exit -> exit.logoutSuccessUrl(PageModel.HOME))
            .sessionManagement(
                session -> session.sessionConcurrency(
                    concurrency -> concurrency.maximumSessions(UNLIMITED).sessionRegistry(registry).expiredUrl(ENDED)
                )
            ).headers(
                headers -> headers.contentSecurityPolicy(policy -> policy.policyDirectives(CONTENT_POLICY))
                    .referrerPolicy(referrer -> referrer.policy(ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN))
                    .httpStrictTransportSecurity(
                        transport -> transport.requestMatcher(AnyRequestMatcher.INSTANCE)
                            .maxAgeInSeconds(TRANSPORT_SECURITY)
                    )
            ).build();
    }

    /**
     * Answers the registry every sign-in is written into.
     *
     * @return the sessions of the application, by the account each is signed in under
     */
    @Bean
    SessionRegistry sessionRegistry() {
        return new SessionRegistryImpl();
    }

    /**
     * Answers what tells the registry that the container ended a session, so a session that lapsed or
     * was signed out of is not held in it any longer.
     *
     * @return the publisher of the container's session events
     */
    @Bean
    HttpSessionEventPublisher sessionEvents() {
        return new HttpSessionEventPublisher();
    }

    /**
     * Answers what proves the password typed into the sign-in form. It compares the password before it asks
     * whether the account is locked or disabled, where the framework would ask first and answer such an
     * account sooner than a wrong password, so no refusal takes less time than another. An address nobody
     * signs in under is compared against a stand-in hash for the same reason.
     *
     * @param repository the accounts as the database holds them
     * @param signIns    every attempt to prove a password, as the policy counts it
     * @param encoder    what compares the typed password with the stored hash
     * @return the one way a password typed into the sign-in form is proved
     */
    @Bean
    AuthenticationProvider signIn(UserRepository repository, SignIns signIns, PasswordEncoder encoder) {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(new Credentials(repository, signIns));
        provider.setPasswordEncoder(encoder);
        provider.setPreAuthenticationChecks(
            _ -> {
                // Nothing is asked of the account before its password is compared.
            }
        );
        provider.setPostAuthenticationChecks(new AccountStatusUserDetailsChecker());
        return provider;
    }

    /**
     * Answers what turns a password into the hash stored in its place, and compares the two.
     *
     * @return the encoder every password of the application passes through
     */
    @Bean
    PasswordEncoder encoder() {
        return new BCryptPasswordEncoder(WORK_FACTOR);
    }
}
