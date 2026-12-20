package org.sample;

import lombok.SneakyThrows;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.oidc.IdTokenClaimNames;
import org.springframework.security.oauth2.core.oidc.OidcScopes;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.AnyRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

/**
 * What this application asks of a caller.
 */
@Configuration(proxyBeanMethods = false)
public final class Security {

    private static final String POLICY = "default-src 'self'; frame-ancestors 'none'";

    // Two years, in seconds, sent on every response: the default writer answers a secure request alone, which
    // behind a proxy that terminates TLS is never one, and a browser ignores the header over plain HTTP.
    private static final long TRANSPORT_SECURITY = 63_072_000L;

    private static final String REGISTRATION = "fixture";

    /**
     * Names this application's client at the identity provider people sign in through, with every endpoint
     * written out, so the application starts without asking the provider anything.
     *
     * @param provider the origin of the identity provider
     * @return the registrations
     */
    @Bean
    ClientRegistrationRepository registrations(@Value("${fixture.identity-provider}") String provider) {
        return new InMemoryClientRegistrationRepository(
            ClientRegistration.withRegistrationId(REGISTRATION)
                .clientId("java-web")
                .clientAuthenticationMethod(ClientAuthenticationMethod.NONE)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri("{baseUrl}/login/oauth2/code/{registrationId}")
                .scope(OidcScopes.OPENID)
                .issuerUri(provider)
                .authorizationUri(provider + "/authorize")
                .tokenUri(provider + "/token")
                .jwkSetUri(provider + "/jwks")
                .userNameAttributeName(IdTokenClaimNames.SUB)
                .build()
        );
    }

    /**
     * Builds the chain every request is decided by.
     *
     * @param http the chain under construction
     * @return the built chain
     */
    @Bean
    @SneakyThrows
    SecurityFilterChain chain(HttpSecurity http) {
        RequestMatcher exit = PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.GET, "/bye");
        return http.authorizeHttpRequests(
            registry -> registry.requestMatchers("/").permitAll()
                .requestMatchers("/about").permitAll()
                .requestMatchers("/hidden").permitAll()
                .requestMatchers("/login").permitAll()
                .requestMatchers("/fragment/row").permitAll()
                .requestMatchers("/css/site.css").permitAll()
                .requestMatchers("/img/mark.svg").permitAll()
                .requestMatchers("/error").permitAll()
                .anyRequest().authenticated()
        ).oauth2Login(login -> login.loginPage("/login")).logout(
            out -> out.logoutRequestMatcher(exit).logoutSuccessUrl("/")
        ).headers(
            headers -> headers.contentSecurityPolicy(policy -> policy.policyDirectives(POLICY))
                .referrerPolicy(referrer -> referrer.policy(ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN))
                .httpStrictTransportSecurity(
                    transport -> transport.requestMatcher(AnyRequestMatcher.INSTANCE)
                        .maxAgeInSeconds(TRANSPORT_SECURITY)
                )
        ).build();
    }
}
