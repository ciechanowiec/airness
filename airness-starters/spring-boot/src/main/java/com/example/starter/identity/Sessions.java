package com.example.starter.identity;

import org.springframework.security.core.session.SessionInformation;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.stereotype.Component;

/**
 * The sessions every account is signed in under. Ending them is how a refusal the identity provider gave in
 * one session takes effect in every other session of the account at once, rather than at the next renewal
 * of each: the next request made under an ended session is sent to the sign-in page.
 */
@Component
public final class Sessions {

    private final SessionRegistry registry;

    /**
     * Reads the sessions from the given registry, which finds them by the name of the reader signed in
     * under each, the address the provider gave.
     *
     * @param registry the sessions of the application, by the reader each is signed in under
     */
    public Sessions(SessionRegistry registry) {
        this.registry = registry;
    }

    /**
     * Ends every session the reader of the given name is signed in under.
     *
     * @param name the name the reader is signed in under, which is the address the provider gave
     */
    public void end(String name) {
        this.registry.getAllSessions(name, false).forEach(SessionInformation::expireNow);
    }
}
