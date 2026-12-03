package com.example.starter.identity;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.example.starter.DatabaseTest;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;

// What follows a sign-out and a refusal at a provider unlike the suite's own: one whose configuration names no
// end-session endpoint, such as Amazon Cognito, which signs people out at an address of its own.
@DatabaseTest
class SignInOutcomesTest {

    private static final String LOGOUT = "https://login.example.test/logout";

    private static final ClientRegistration REGISTRATION = ClientRegistration.withRegistrationId("app")
        .clientId("app")
        .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
        .redirectUri("{baseUrl}/login/oauth2/code/{registrationId}")
        .authorizationUri("https://login.example.test/authorize")
        .tokenUri("https://login.example.test/token")
        .build();

    private final SignIns signIns;

    private final Clock clock;

    private final JdbcTemplate database;

    SignInOutcomesTest(SignIns signIns, Clock clock, JdbcTemplate database) {
        this.signIns = signIns;
        this.clock = clock;
        this.database = database;
    }

    private SignInOutcomes outcomes(String logoutUrl) {
        return new SignInOutcomes(
            this.signIns, this.clock, _ -> REGISTRATION,
            new SignInSettings("https://login.example.test", "web", "secret", "roles", logoutUrl, "")
        );
    }

    private static OAuth2AuthenticationToken reader() {
        String email = Accounts.fresh("leaving");
        return new OAuth2AuthenticationToken(
            new DefaultOAuth2User(List.of(Role.USER), Map.of("email", email), "email"), List.of(Role.USER), "app"
        );
    }

    @SneakyThrows
    private static String signedOut(SignInOutcomes outcomes, OAuth2AuthenticationToken reader) {
        MockHttpServletResponse response = new MockHttpServletResponse();
        outcomes.onLogoutSuccess(new MockHttpServletRequest("POST", "/logout"), response, reader);
        return Objects.requireNonNull(response.getRedirectedUrl());
    }

    @Test
    void sendsTheReaderOnToTheLogoutAddressWithTheClientAndTheWayBack() {
        assertEquals(
            "%s?client_id=web&logout_uri=http://localhost/".formatted(LOGOUT), signedOut(
                this.outcomes(LOGOUT), reader()
            )
        );
    }

    @Test
    void sendsTheReaderHomeWhereTheProviderNamesNowhereToSignOut() {
        assertEquals("/", signedOut(this.outcomes(""), reader()));
    }

    @Test
    @SneakyThrows
    void sendsSomebodyWhoWasNotSignedInHome() {
        MockHttpServletResponse response = new MockHttpServletResponse();
        this.outcomes(LOGOUT).onLogoutSuccess(new MockHttpServletRequest("POST", "/logout"), response, null);
        assertEquals("/", response.getRedirectedUrl());
    }

    private long recorded(String target) {
        return Objects.requireNonNull(
            this.database.queryForObject("SELECT COUNT(*) FROM audit_event WHERE target = ?", Long.class, target)
        );
    }

    @SneakyThrows
    private void refuse(String code) {
        this.outcomes("").onAuthenticationFailure(
            new MockHttpServletRequest("GET", "/login/oauth2/code/app"), new MockHttpServletResponse(),
            new OAuth2AuthenticationException(new OAuth2Error(code))
        );
    }

    @Test
    void recordsTheErrorCodeOfARefusal() {
        long before = this.recorded("temporarily_unavailable");
        this.refuse("temporarily_unavailable");
        assertEquals(before + 1, this.recorded("temporarily_unavailable"));
    }

    @Test
    void recordsAnErrorCodeOfACallersChoosingAsUnrecognized() {
        String written = "access_denied <script>\nforged entry";
        long before = this.recorded("unrecognized_error");
        this.refuse(written);
        this.refuse("x".repeat(65));
        assertAll(
            () -> assertEquals(before + 2, this.recorded("unrecognized_error")),
            () -> assertEquals(0L, this.recorded(written))
        );
    }

    @Test
    @SneakyThrows
    void recordsARefusalOfAnyKindAndSendsTheReaderBackToSignIn() {
        MockHttpServletResponse response = new MockHttpServletResponse();
        this.outcomes("").onAuthenticationFailure(
            new MockHttpServletRequest("GET", "/login/oauth2/code/app"), response, new BadCredentialsException(
                "refused"
            )
        );
        assertAll(
            () -> assertEquals(LoginPages.REFUSED, response.getRedirectedUrl()),
            () -> assertEquals(
                1L,
                this.database.queryForObject(
                    "SELECT COUNT(*) FROM audit_event WHERE target = 'BadCredentialsException'", Long.class
                )
            )
        );
    }
}
