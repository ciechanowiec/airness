package eu.ciechanowiec.airness.maven.node.project;

import java.net.URI;
import java.util.Optional;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import lombok.experimental.UtilityClass;

/**
 * A registry address the npm configuration names, which may carry a credential and may be no URL at all.
 */
@UtilityClass
public final class RegistryAddress {

    // A scheme as RFC 3986 spells one, which holds no user information, so it is the one part before it kept.
    private static final Pattern SCHEME = Pattern.compile("^[A-Za-z][A-Za-z0-9+.-]*://");

    /**
     * A registry address the npm configuration names, parsed.
     *
     * <p>The exception {@link URI#create(String)} throws quotes the whole address in its message, a credential
     * included, so it is dropped rather than carried as the cause.
     *
     * @param address the address
     * @return the address as a {@link URI}
     * @throws IllegalStateException when the address is no {@link URI}, naming it without anything that could be
     *                               a credential
     */
    static URI parse(String address) {
        return parsed(address).orElseThrow(
            () -> new IllegalStateException(
                "The npm configuration names " + withoutCredentials(address) + " as a registry, which is no URL;"
                    + " correct the address in .npmrc or the npm_config_registry variable"
            )
        );
    }

    private static Optional<URI> parsed(String address) {
        try {
            return Optional.of(URI.create(address));
        } catch (IllegalArgumentException _) {
            return Optional.empty();
        }
    }

    /**
     * An address that is no URL, as a message may print it. Its user information may hold any character, a slash, a
     * question mark or a hash included, so everything up to its last at sign goes first, after a well-formed scheme
     * where the address opens with one, and then its query and fragment, which may carry a token.
     *
     * @param address the address
     * @return what is left
     */
    static String withoutCredentials(String address) {
        String scheme = SCHEME.matcher(address).results().map(MatchResult::group).findFirst().orElse("");
        int at = address.lastIndexOf('@');
        String rest = at < 0 ? address.substring(scheme.length()) : address.substring(at + 1);
        return (scheme + rest).replaceFirst("[?#].*$", "");
    }
}
