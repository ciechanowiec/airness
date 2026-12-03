package com.example.starter.identity;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * The identity provider everybody signs in through with OpenID Connect, and this application's client there.
 * Each value comes from the environment, and a start that is missing a required one fails rather than
 * signing people in somewhere else.
 *
 * @param issuer         the issuer the provider names itself with, exactly as its tokens carry it
 * @param clientId       the identifier of this application's client at the provider
 * @param clientSecret   the secret this application's client authenticates with
 * @param rolesClaim     the claim of the ID token that carries the roles of this application, such as
 *                       {@code roles}
 * @param logoutUrl      where the provider signs a person out, for a provider whose configuration names no
 *                       end-session endpoint, and empty where it names one
 * @param internalOrigin the origin the server reaches the provider at where that differs from the issuer's,
 *                       such as inside a network of containers, and empty where the server reaches the issuer
 */
@Validated
@ConfigurationProperties(prefix = "app.oidc", ignoreUnknownFields = false)
public record SignInSettings(
    @NotBlank String issuer,
    @NotBlank String clientId,
    @NotBlank String clientSecret,
    @NotBlank String rolesClaim,
    String logoutUrl,
    String internalOrigin
) {
}
