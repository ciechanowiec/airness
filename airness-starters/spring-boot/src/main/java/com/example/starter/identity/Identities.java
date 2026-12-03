package com.example.starter.identity;

import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserService;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserService;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.oidc.StandardClaimNames;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Component;

/**
 * Who the identity provider signed in, as the application knows them: the account the provider's answer
 * describes, created or brought up to date, and the one role of this application it grants. It runs at
 * every sign-in and again at every renewal of a session, so a change the provider makes to the name, the
 * address or the role reaches the account and the session at the next renewal.
 *
 * <p>A person the provider grants no role of this application, or names without an address, is refused,
 * and so is one whose address another account already has, because a sign-in may not take an account over.
 */
@Component
public final class Identities implements OAuth2UserService<OidcUserRequest, OidcUser> {

    private final OidcUserService described;

    private final SignIns signIns;

    private final String rolesClaim;

    /**
     * Writes the accounts through the given application layer and reads the roles from the claim the
     * settings name.
     *
     * @param signIns  the accounts as the provider describes them
     * @param settings the provider, and the claim that carries the roles
     */
    public Identities(SignIns signIns, SignInSettings settings) {
        this.described = new OidcUserService();
        this.signIns = signIns;
        this.rolesClaim = settings.rolesClaim();
    }

    /**
     * Answers the reader the provider signed in, holding the role it grants.
     *
     * @param request the tokens the provider issued, with this application's client
     * @return the reader, named by their address
     * @throws OAuth2AuthenticationException when the provider grants no role of this application, names
     *                                       no address, or gives an address it did not verify or another
     *                                       account has
     */
    @Override
    public OidcUser loadUser(OidcUserRequest request) {
        OidcUser person = this.described.loadUser(request);
        Role role = Role.grantedBy(this.roles(person)).orElseThrow(() -> refusal(OAuth2ErrorCodes.ACCESS_DENIED));
        String email = Optional.ofNullable(person.getEmail())
            .filter(address -> !address.isBlank())
            .orElseThrow(() -> refusal(OAuth2ErrorCodes.INVALID_REQUEST));
        // An ID token names its subject always, which the decoder has already checked.
        String subject = Objects.requireNonNull(request.getIdToken().getSubject(), "An ID token names its subject");
        UserProfile profile = new UserProfile(email, nameOf(person, email));
        try {
            this.signIns.admitted(new Claimed(subject, profile, Boolean.TRUE.equals(person.getEmailVerified()), role));
        } catch (IllegalStateException exception) {
            throw new OAuth2AuthenticationException(new OAuth2Error(OAuth2ErrorCodes.ACCESS_DENIED), exception);
        }
        return new DefaultOidcUser(List.of(role), person.getIdToken(), person.getUserInfo(), StandardClaimNames.EMAIL);
    }

    // The claim holds a list of values, or a single one where the provider grants one role.
    private Collection<String> roles(OidcUser person) {
        Object claimed = person.getClaims().get(this.rolesClaim);
        if (claimed instanceof Collection<?> values) {
            return values.stream().map(String::valueOf).toList();
        }
        return Optional.ofNullable(claimed).map(String::valueOf).stream().toList();
    }

    // The full name where the provider gives one, else the given and family names it gives, else the address.
    private static String nameOf(OidcUser person, String email) {
        String parts = String.join(
            " ", Objects.requireNonNullElse(person.getGivenName(), ""),
            Objects.requireNonNullElse(person.getFamilyName(), "")
        ).strip();
        return Stream.of(Objects.requireNonNullElse(person.getFullName(), ""), parts)
            .filter(name -> !name.isBlank())
            .findFirst()
            .orElse(email);
    }

    private static OAuth2AuthenticationException refusal(String code) {
        return new OAuth2AuthenticationException(new OAuth2Error(code));
    }
}
