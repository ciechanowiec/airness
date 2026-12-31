package com.example.starter.identity;

import com.example.starter.language.LanguagePages;
import com.example.starter.web.PageModel;
import java.net.URI;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.HttpSessionOAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizedClientRepository;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.firewall.HttpFirewall;
import org.springframework.security.web.firewall.StrictHttpFirewall;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;
import org.springframework.security.web.util.matcher.AnyRequestMatcher;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;
import org.springframework.session.security.SpringSessionBackedSessionRegistry;

/**
 * Who may reach the application, and what a caller may reach without saying who they are.
 *
 * <p>Every public address is named one at a time, with its method, and the last word is that anything
 * else needs somebody signed in, because a chain whose last word is weaker makes every line above it
 * decorative. Which role may do what is not decided here: it is stated on the application layer, where
 * the same rule covers a hidden button and a request that was made anyway.
 *
 * <p>Nobody signs in with a password here. The sign-in page sends the reader to the identity provider with
 * OpenID Connect, the provider proves who they are and which role of this application it grants, and its
 * answer opens a session. The session is kept in the database, so every instance of the application reads
 * it, and {@link SessionPolicy} holds it to its limits and renews it with the provider. Signing out ends the
 * session here and at the provider.
 *
 * <p>The application is reached over HTTPS alone. Every response tells the browser so for two years, and the
 * configuration marks the session cookie Secure, so neither a first request typed without a scheme nor a link
 * to plain HTTP carries the session in the clear.
 */
@Configuration(proxyBeanMethods = false)
@EnableWebSecurity
@EnableMethodSecurity(prePostEnabled = true)
@EnableConfigurationProperties(SignInSettings.class)
public final class WebSecurity {

    // Where the container sends a request that ended in a failure, which is a dispatch of its own that
    // this chain covers too. It is open, so a reader who has not signed in is shown the failure rather
    // than the sign-in page, and it discloses a status and nothing else.
    private static final String FAILURE = "/error";

    private static final String HEALTH = "/actuator/health";

    // What a container platform asks before it sends the instance traffic, and whether it is still alive.
    private static final String LIVENESS = HEALTH + "/liveness";

    private static final String READINESS = HEALTH + "/readiness";

    private static final int UNLIMITED = -1;

    private static final char NUL = '\0';

    // Two years, in seconds. The header is written on every response, where the framework's default writes it
    // on a secure request alone: behind the proxy that terminates TLS for a deployment the application sees
    // plain HTTP and would never send it, and a browser ignores the header on a plain HTTP response, so a
    // developer's machine is held to nothing by it.
    private static final long TRANSPORT_SECURITY = 63_072_000L;

    /**
     * Answers the chain every request passes through.
     *
     * @param http     the chain under construction, which the container supplies
     * @param settings the identity provider and this application's client there
     * @param outcomes what follows a sign-in, a refused one and a sign-out
     * @param policy   the limits of a session and its renewal with the provider
     * @return the chain that leaves the public addresses open and needs a signed-in reader for the rest
     */
    @Bean
    @SneakyThrows
    SecurityFilterChain chain(
        HttpSecurity http, SignInSettings settings, SignInOutcomes outcomes, SessionPolicy policy
    ) {
        // The reader the provider signed in is read by Identities, and the sessions are written into the
        // registry below, both of which the chain finds among the beans of the application.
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
                .requestMatchers(HttpMethod.GET, LIVENESS).permitAll()
                .requestMatchers(HttpMethod.GET, READINESS).permitAll()
                .anyRequest().authenticated()
        ).oauth2Login(
            login -> login.loginPage(LoginPages.LOGIN).successHandler(outcomes).failureHandler(outcomes)
        ).logout(exit -> exit.logoutSuccessHandler(outcomes))
            .addFilterBefore(policy::filter, AuthorizationFilter.class)
            .sessionManagement(
                session -> session.sessionConcurrency(
                    concurrency -> concurrency.maximumSessions(UNLIMITED).expiredUrl(LoginPages.ENDED)
                )
            ).headers(
                headers -> headers.contentSecurityPolicy(content -> content.policyDirectives(contentPolicy(settings)))
                    .referrerPolicy(referrer -> referrer.policy(ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN))
                    .httpStrictTransportSecurity(
                        transport -> transport.requestMatcher(AnyRequestMatcher.INSTANCE)
                            .maxAgeInSeconds(TRANSPORT_SECURITY)
                    )
            ).build();
    }

    /**
     * Answers what every request is held to before the chain reads it. Beside what the framework refuses,
     * a parameter whose value holds the NUL character is refused as a bad request: no field of a form
     * writes one, and the database stores none, so it would fail the query it reaches.
     *
     * @return the firewall in front of the chain
     */
    @Bean
    HttpFirewall firewall() {
        StrictHttpFirewall firewall = new StrictHttpFirewall();
        firewall.setAllowedParameterValues(value -> value.indexOf(NUL) < 0);
        return firewall;
    }

    /**
     * Answers this application's client at the identity provider, read from the provider's configuration
     * the first time somebody signs in.
     *
     * @param settings the provider and this application's client there
     * @return the client
     */
    @Bean
    ClientRegistrationRepository registrations(SignInSettings settings) {
        return new Registrations(settings);
    }

    /**
     * Answers where the tokens of a reader are kept: in their session, which the database holds, so every
     * instance of the application renews them and none outlives the session.
     *
     * @return the tokens of every reader, by session
     */
    @Bean
    OAuth2AuthorizedClientRepository authorizedClients() {
        return new HttpSessionOAuth2AuthorizedClientRepository();
    }

    /**
     * Answers the registry of the sessions, which reads them from the database by the reader each is signed
     * in under, so ending them ends them on every instance of the application.
     *
     * @param sessions the sessions as the database holds them
     * @return the sessions of the application, by the reader each is signed in under
     */
    @Bean
    SessionRegistry sessionRegistry(FindByIndexNameSessionRepository<? extends Session> sessions) {
        return registryOf(sessions);
    }

    private static <S extends Session> SessionRegistry registryOf(FindByIndexNameSessionRepository<S> sessions) {
        return new SpringSessionBackedSessionRegistry<>(sessions);
    }

    // Everything the pages use is served by this application, so every kind of resource is held to this
    // origin. A script or a style written inline is refused, which is why the templates carry no code.
    // Forms post only here, and to the identity provider, which signing out is sent on to: the origin of its
    // issuer, or of the address the settings give it to sign people out at. Nothing may frame a page.
    private static String contentPolicy(SignInSettings settings) {
        String provider = Stream.of(settings.issuer(), settings.logoutUrl())
            .filter(address -> !address.isBlank())
            .map(URI::create)
            .map(address -> "%s://%s".formatted(address.getScheme(), address.getRawAuthority()))
            .distinct()
            .collect(Collectors.joining(" "));
        return "default-src 'self'; base-uri 'self'; form-action 'self' %s; frame-ancestors 'none'; object-src 'none'"
            .formatted(provider);
    }
}
