package com.example.starter.identity;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.web.HttpSessionOAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;

/**
 * The sessions of the application as the database holds them, found by the address each reader signed in
 * under, which a test moves forward in time the way the passing of time would: an access token that lapsed, a
 * provider that went away, a session that began long ago.
 *
 * <p>Nothing here judges anything: every method answers a value or changes the sessions, and the tests assert.
 */
public final class StoredSessions {

    // Where the tokens of a reader are kept in their session, under the name the framework writes them by.
    private static final String CLIENTS = HttpSessionOAuth2AuthorizedClientRepository.class.getName()
        + ".AUTHORIZED_CLIENTS";

    // A port nothing listens on, so a request to it is refused at once.
    private static final String NOWHERE = "http://127.0.0.1:9/token";

    private static final Duration AGO = Duration.ofMinutes(10);

    private final FindByIndexNameSessionRepository<? extends Session> sessions;

    /**
     * Reads and changes the sessions of the given repository.
     *
     * @param sessions the sessions as the database holds them
     */
    public StoredSessions(FindByIndexNameSessionRepository<? extends Session> sessions) {
        this.sessions = sessions;
    }

    /**
     * Answers whether any session of the reader at the given address is still kept.
     *
     * @param email the address the reader signed in under
     * @return whether the database holds a session of theirs
     */
    public boolean kept(String email) {
        return !this.sessions.findByPrincipalName(email).isEmpty();
    }

    /**
     * Lets the access token of every session of the reader lapse, so the next request renews it.
     *
     * @param email the address the reader signed in under
     */
    public void lapsed(String email) {
        this.clientsChanged(email, registration -> registration);
    }

    /**
     * Lets the access token of every session of the reader lapse, and sends its renewal to a provider that
     * cannot be reached.
     *
     * @param email the address the reader signed in under
     */
    public void unreachable(String email) {
        this.clientsChanged(
            email, registration -> ClientRegistration.withClientRegistration(registration).tokenUri(NOWHERE).build()
        );
    }

    /**
     * Moves the beginning of every session of the reader to the given instant.
     *
     * @param email the address the reader signed in under
     * @param began when the sessions are to have begun
     */
    public void begun(String email, Instant began) {
        changed(this.sessions, email, session -> session.setAttribute(SessionPolicy.BEGAN, began));
    }

    private void clientsChanged(String email, UnaryOperator<ClientRegistration> provider) {
        changed(
            this.sessions, email, session -> {
                Map<String, OAuth2AuthorizedClient> clients = new HashMap<>(
                    Objects.requireNonNull(session.<Map<String, OAuth2AuthorizedClient>>getAttribute(CLIENTS))
                );
                clients.replaceAll((_, client) -> expired(client, provider.apply(client.getClientRegistration())));
                session.setAttribute(CLIENTS, clients);
            }
        );
    }

    private static OAuth2AuthorizedClient expired(OAuth2AuthorizedClient client, ClientRegistration registration) {
        OAuth2AccessToken token = client.getAccessToken();
        Instant now = Instant.now();
        OAuth2AccessToken lapsed = new OAuth2AccessToken(
            token.getTokenType(), token.getTokenValue(), now.minus(AGO), now.minusSeconds(1), token.getScopes()
        );
        return new OAuth2AuthorizedClient(registration, client.getPrincipalName(), lapsed, client.getRefreshToken());
    }

    private static <S extends Session> void changed(
        FindByIndexNameSessionRepository<S> repository, String email, Consumer<Session> change
    ) {
        for (S session : repository.findByPrincipalName(email).values()) {
            change.accept(session);
            repository.save(session);
        }
    }
}
