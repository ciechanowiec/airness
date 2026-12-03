package com.example.starter;

import org.springframework.boot.web.server.context.WebServerInitializedEvent;
import org.springframework.context.event.EventListener;

/**
 * Creates the realm of the suite once the application of the suite listens, because the realm names the
 * address the provider sends a reader back to, whose port the server chose.
 */
public final class RealmImport {

    /**
     * Creates the realm for the port the server now listens on.
     *
     * @param event what the server announced once it listened
     */
    @EventListener
    public void imported(WebServerInitializedEvent event) {
        Realm.imported(event.getWebServer().getPort());
    }
}
