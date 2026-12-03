package com.example.starter.identity;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.example.starter.DatabaseTest;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.oidc.IdTokenClaimNames;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

// What the provider's answer makes of the reader, in the shapes a provider other than the suite's own sends it:
// roles as one value, names in parts, no name at all, no address. The registration names no user information
// endpoint, so the ID token alone is read.
@DatabaseTest
class IdentitiesTest {

    private static final ClientRegistration REGISTRATION = ClientRegistration.withRegistrationId("app")
        .clientId("app")
        .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
        .redirectUri("{baseUrl}/login/oauth2/code/{registrationId}")
        .authorizationUri("https://provider.example.test/authorize")
        .tokenUri("https://provider.example.test/token")
        .userNameAttributeName(IdTokenClaimNames.SUB)
        .build();

    private static final Duration LIFETIME = Duration.ofMinutes(5);

    private static final String ROLES = "roles";

    private static final String USER = "user";

    private final Identities users;

    private final UserRepository repository;

    IdentitiesTest(Identities users, UserRepository repository) {
        this.users = users;
        this.repository = repository;
    }

    private static OidcUserRequest request(Map<String, Object> claims) {
        Instant now = Instant.now();
        OidcIdToken token = OidcIdToken.withTokenValue("id-token")
            .subject(UUID.randomUUID().toString())
            .issuedAt(now)
            .expiresAt(now.plus(LIFETIME))
            .claims(present -> present.putAll(claims))
            .build();
        OAuth2AccessToken access = new OAuth2AccessToken(
            OAuth2AccessToken.TokenType.BEARER, "access-token", now, now.plus(LIFETIME), Set.of("openid")
        );
        return new OidcUserRequest(REGISTRATION, access, token);
    }

    private static String refusal(Map<String, Object> claims, Identities users) {
        return assertThrows(OAuth2AuthenticationException.class, () -> users.loadUser(request(claims)))
            .getError()
            .getErrorCode();
    }

    @Test
    void readsARoleTheProviderSendsAsOneValueAndNamesTheReaderByTheirAddress() {
        String email = Accounts.fresh("single");
        OidcUser reader = this.users.loadUser(
            request(Map.of("email", email, "email_verified", true, ROLES, "admin", "name", "Spec single"))
        );
        User account = this.repository.findByProfileEmail(email).orElseThrow();
        assertAll(
            () -> assertEquals(email, reader.getName()),
            () -> assertEquals(Set.of(Role.ADMIN), Set.copyOf(reader.getAuthorities())),
            () -> assertEquals(Role.ADMIN, account.getRole()),
            () -> assertEquals("Spec single", account.getProfile().fullName())
        );
    }

    @Test
    void namesTheAccountByTheGivenAndFamilyNamesWhereTheProviderSendsNoFullName() {
        String email = Accounts.fresh("parts");
        this.users.loadUser(
            request(
                Map.of(
                    "email", email, "email_verified", true, ROLES, USER, "given_name", "Ada", "family_name", "Byron"
                )
            )
        );
        assertEquals("Ada Byron", this.repository.findByProfileEmail(email).orElseThrow().getProfile().fullName());
    }

    @Test
    void leavesOutANamePartTheProviderSendsBlank() {
        String email = Accounts.fresh("blank");
        this.users.loadUser(
            request(
                Map.of("email", email, "email_verified", true, ROLES, USER, "given_name", "Ada", "family_name", " ")
            )
        );
        assertEquals("Ada", this.repository.findByProfileEmail(email).orElseThrow().getProfile().fullName());
    }

    @Test
    void namesTheAccountByItsAddressWhereTheProviderSendsNoName() {
        String email = Accounts.fresh("nameless");
        this.users.loadUser(request(Map.of("email", email, "email_verified", true, ROLES, USER)));
        assertEquals(email, this.repository.findByProfileEmail(email).orElseThrow().getProfile().fullName());
    }

    @Test
    void refusesAReaderTheProviderGrantsNoRole() {
        assertEquals("access_denied", refusal(Map.of("email", Accounts.fresh("roleless")), this.users));
    }

    @Test
    void refusesAReaderTheProviderNamesNoAddress() {
        assertEquals("invalid_request", refusal(Map.of(ROLES, USER), this.users));
    }

    @Test
    void refusesAReaderTheProviderNamesABlankAddress() {
        assertEquals("invalid_request", refusal(Map.of("email", " ", ROLES, USER), this.users));
    }
}
