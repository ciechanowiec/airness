package com.example.starter.identity;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Clock;
import java.util.Optional;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.client.oidc.web.logout.OidcClientInitiatedLogoutSuccessHandler;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.security.web.authentication.SavedRequestAwareAuthenticationSuccessHandler;
import org.springframework.security.web.authentication.SimpleUrlAuthenticationFailureHandler;
import org.springframework.security.web.authentication.logout.LogoutSuccessHandler;
import org.springframework.security.web.util.UrlUtils;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * What follows the answer the identity provider sends back, and what follows signing out.
 *
 * <p>A sign-in that was let in notes when the session began, which the absolute limit of
 * {@link SessionPolicy} counts from, is recorded, and goes on to the page the reader asked for before
 * signing in. One that was refused, whether by the provider, by the application or because the answer could
 * not be trusted, is recorded by the reason and sent back to the sign-in page, which says the same thing
 * whatever the reason.
 *
 * <p>A sign-out is recorded, and the reader goes on to the provider, which ends its own session too and
 * sends the reader back to the home page, so the next sign-in asks for the password again. A provider names
 * where it signs people out in its configuration, as its end-session endpoint, and the reader is sent there
 * with the ID token of the sign-in. A provider that names none, such as Amazon Cognito, signs people out at
 * the address the settings give, which is asked with the client and the address to come back to. A
 * provider that names neither leaves the reader on the home page, signed out here alone.
 */
@Component
public final class SignInOutcomes
                                  implements AuthenticationSuccessHandler, AuthenticationFailureHandler,
                                  LogoutSuccessHandler {

    private static final String END_SESSION = "end_session_endpoint";

    // The shape of an error code of OAuth 2.0 and OpenID Connect. The code of a refusal may come from the
    // query of the answer, which whoever started the sign-in wrote, so any other value is recorded as one
    // that was not recognized, and the trail never holds text of a caller's choosing.
    private static final Pattern ERROR_CODE = Pattern.compile("[a-z_]{1,64}");

    private static final String UNRECOGNIZED = "unrecognized_error";

    private final SignIns signIns;

    private final Clock clock;

    private final ClientRegistrationRepository registrations;

    private final SignInSettings settings;

    private final AuthenticationSuccessHandler onward;

    private final AuthenticationFailureHandler back;

    private final OidcClientInitiatedLogoutSuccessHandler provider;

    /**
     * Records every outcome through the given application layer, and signs readers out at the provider the
     * given registrations describe.
     *
     * @param signIns       every sign-in and sign-out, as the application records it
     * @param clock         the clock the start of a session is read from
     * @param registrations this application's client at the provider
     * @param settings      the provider, and where it signs people out where its configuration names nowhere
     */
    public SignInOutcomes(
        SignIns signIns, Clock clock, ClientRegistrationRepository registrations, SignInSettings settings
    ) {
        this.signIns = signIns;
        this.clock = clock;
        this.registrations = registrations;
        this.settings = settings;
        this.onward = new SavedRequestAwareAuthenticationSuccessHandler();
        this.back = new SimpleUrlAuthenticationFailureHandler(LoginPages.REFUSED);
        this.provider = new OidcClientInitiatedLogoutSuccessHandler(registrations);
        this.provider.setPostLogoutRedirectUri("{baseUrl}/");
    }

    /**
     * Notes when the session began, records the sign-in and sends the reader on.
     *
     * @param request        the request that carried the provider's answer
     * @param response       the response the reader is sent on with
     * @param authentication the reader the provider signed in
     * @throws IOException      when the response cannot be written
     * @throws ServletException when the response cannot be sent
     */
    @Override
    public void onAuthenticationSuccess(
        HttpServletRequest request, HttpServletResponse response, Authentication authentication
    ) throws IOException, ServletException {
        request.getSession().setAttribute(SessionPolicy.BEGAN, this.clock.instant());
        this.signIns.succeeded(authentication.getName());
        this.onward.onAuthenticationSuccess(request, response, authentication);
    }

    /**
     * Records the refusal and sends the reader back to the sign-in page.
     *
     * @param request   the request that carried the provider's answer
     * @param response  the response the reader is sent back with
     * @param exception why the sign-in was refused
     * @throws IOException      when the response cannot be written
     * @throws ServletException when the response cannot be sent
     */
    @Override
    public void onAuthenticationFailure(
        HttpServletRequest request, HttpServletResponse response, AuthenticationException exception
    ) throws IOException, ServletException {
        String reason = exception instanceof OAuth2AuthenticationException refused
            ? Optional.of(refused.getError().getErrorCode())
                .filter(code -> ERROR_CODE.matcher(code).matches())
                .orElse(UNRECOGNIZED)
            : exception.getClass().getSimpleName();
        this.signIns.refused(reason);
        this.back.onAuthenticationFailure(request, response, exception);
    }

    /**
     * Records the sign-out and sends the reader on to sign out at the provider.
     *
     * @param request        the request that signed out
     * @param response       the response the reader is sent on with
     * @param authentication the reader who signed out, or nothing where nobody was signed in
     * @throws IOException      when the response cannot be written
     * @throws ServletException when the response cannot be sent
     */
    @Override
    public void onLogoutSuccess(
        HttpServletRequest request, HttpServletResponse response, @Nullable Authentication authentication
    ) throws IOException, ServletException {
        Optional<Authentication> reader = Optional.ofNullable(authentication);
        reader.map(Authentication::getName).ifPresent(this.signIns::signedOut);
        boolean elsewhere = reader.filter(_ -> !this.settings.logoutUrl().isBlank())
            .filter(signedOut -> !this.endsSessions(signedOut))
            .isPresent();
        if (elsewhere) {
            String home = UrlUtils.buildFullRequestUrl(
                request.getScheme(), request.getServerName(), request.getServerPort(), request.getContextPath() + "/",
                null
            );
            response.sendRedirect(
                UriComponentsBuilder.fromUriString(this.settings.logoutUrl())
                    .queryParam("client_id", this.settings.clientId())
                    .queryParam("logout_uri", home)
                    .encode()
                    .build()
                    .toUriString()
            );
        } else {
            this.provider.onLogoutSuccess(request, response, authentication);
        }
    }

    // Whether the provider of the reader's sign-in names an end-session endpoint in its configuration.
    private boolean endsSessions(Authentication authentication) {
        return Optional.of(authentication)
            .filter(OAuth2AuthenticationToken.class::isInstance)
            .map(OAuth2AuthenticationToken.class::cast)
            .map(reader -> this.registrations.findByRegistrationId(reader.getAuthorizedClientRegistrationId()))
            .map(registration -> registration.getProviderDetails().getConfigurationMetadata())
            .filter(metadata -> metadata.containsKey(END_SESSION))
            .isPresent();
    }
}
