package com.example.starter.language;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Optional;

/**
 * An address of this application that a reader is sent back to. It is read out of a request, so it is
 * held to being a path of this application before anybody is redirected to it: an address naming
 * another host, by a scheme or by a leading pair of slashes, is answered with the home page instead, and
 * so is a text that is no address at all.
 *
 * @param address the address the reader is sent back to, always beginning with a single slash
 */
public record LocalAddress(URI address) {

    private static final String ROOT = "/";

    private static final URI HOME = URI.create(ROOT);

    /**
     * Answers the address the given path leads back to, which is the path itself where it stays within
     * this application and the home page otherwise.
     *
     * @param asked the path the request asked to be sent back to
     * @return the address a reader may be sent back to
     */
    public static LocalAddress of(String asked) {
        boolean local = asked.startsWith(ROOT) && !asked.startsWith("//");
        return new LocalAddress(local ? parsed(asked).orElse(HOME) : HOME);
    }

    // A backslash, which a browser reads as a slash, and a tab, which it leaves out, are in no address, so
    // neither turns a path into the name of another host.
    private static Optional<URI> parsed(String asked) {
        try {
            return Optional.of(new URI(asked));
        } catch (URISyntaxException _) {
            return Optional.empty();
        }
    }
}
