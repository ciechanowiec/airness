package com.example.starter.identity;

import java.net.URI;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.jspecify.annotations.Nullable;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.ClientRegistrations;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.core.oidc.IdTokenClaimNames;
import org.springframework.security.oauth2.core.oidc.OidcScopes;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * This application's client at the identity provider, read from the provider's own configuration the first
 * time somebody signs in, and kept from then on. The application therefore starts whether or not the
 * provider answers, and a provider that cannot be reached refuses the sign-ins it cannot answer rather than
 * the start of the application.
 *
 * <p>The configuration is asked at the issuer, or at the internal origin where the server reaches the
 * provider elsewhere than a browser does, as inside a network of containers. The provider is trusted only
 * where it names itself with the configured issuer, which every token it signs carries too.
 *
 * <p>A sign-in asks for the address and the name besides the subject, and proves the code it redeems with
 * PKCE. {@link Identities} then names the reader by their address, which is what every page and every
 * owner of a task is read by, once it has made sure the provider gave one.
 */
public final class Registrations implements ClientRegistrationRepository {

    /**
     * The one registration of the application, which every address of the sign-in names.
     */
    public static final String ID = "app";

    private static final String DISCOVERY = "/.well-known/openid-configuration";

    private static final Duration CONNECTING = Duration.ofSeconds(5);

    private static final Duration READING = Duration.ofSeconds(10);

    private final SignInSettings settings;

    private final RestClient client;

    // Where a registration is looked up: before the provider has been asked, a lookup that asks it and puts the
    // registration it answers in its own place, and from then on that registration, in the repository Spring
    // Security ships, which answers another identifier as every repository answers it.
    private final AtomicReference<ClientRegistrationRepository> known;

    /**
     * Reads the provider the given settings name.
     *
     * @param settings the provider and this application's client there
     */
    Registrations(SignInSettings settings) {
        this.settings = settings;
        SimpleClientHttpRequestFactory requests = new SimpleClientHttpRequestFactory();
        requests.setConnectTimeout(CONNECTING);
        requests.setReadTimeout(READING);
        this.client = RestClient.builder().requestFactory(requests).build();
        this.known = new AtomicReference<>(registrationId -> this.discovered().findByRegistrationId(registrationId));
    }

    /**
     * Answers the registration of the given identifier, asking the provider for its configuration the first
     * time.
     *
     * @param registrationId the identifier of the registration
     * @return the registration, or nothing where the identifier is not this application's
     */
    @Override
    public @Nullable ClientRegistration findByRegistrationId(String registrationId) {
        return Objects.requireNonNull(this.known.get(), "A lookup is always in place").findByRegistrationId(
            registrationId
        );
    }

    private ClientRegistrationRepository discovered() {
        Map<String, Object> configuration = Optional.ofNullable(
            this.client.get().uri(this.location()).retrieve().body(
                new ParameterizedTypeReference<Map<String, Object>>() {
                }
            )
        ).filter(answer -> this.settings.issuer().equals(answer.get("issuer")))
            .orElseThrow(
                () -> new IllegalStateException(
                    "The provider asked at %s does not name itself %s".formatted(
                        this.location(), this.settings.issuer()
                    )
                )
            );
        ClientRegistrationRepository found = new InMemoryClientRegistrationRepository(
            ClientRegistrations.fromOidcConfiguration(configuration)
                .registrationId(ID)
                .clientId(this.settings.clientId())
                .clientSecret(this.settings.clientSecret())
                .scope(OidcScopes.OPENID, OidcScopes.EMAIL, OidcScopes.PROFILE)
                .userNameAttributeName(IdTokenClaimNames.SUB)
                .clientSettings(ClientRegistration.ClientSettings.builder().requireProofKey(true).build())
                .build()
        );
        this.known.set(found);
        return found;
    }

    private URI location() {
        URI issuer = URI.create(this.settings.issuer().replaceFirst("/+$", "") + DISCOVERY);
        if (this.settings.internalOrigin().isBlank()) {
            return issuer;
        }
        URI internal = URI.create(this.settings.internalOrigin());
        return UriComponentsBuilder.fromUri(issuer)
            .scheme(internal.getScheme())
            .host(internal.getHost())
            .port(internal.getPort())
            .build(true)
            .toUri();
    }
}
