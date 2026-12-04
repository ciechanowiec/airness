package eu.ciechanowiec.airness.governance.container;

import java.util.regex.Pattern;
import lombok.experimental.UtilityClass;

/**
 * The one spelling of a container image pinned by digest: a repository, a tag and a SHA-256 digest.
 *
 * <p>The digest is what makes it a pin, since a tag can be republished against different bytes. The tag is
 * required beside it, because it is what a reader, an update and a freshness check read the release from.
 */
@UtilityClass
public final class DigestPin {

    /**
     * A pinned reference, with the groups {@code name}, {@code tag} and {@code digest}.
     */
    public static final Pattern PATTERN = Pattern.compile(
        "^(?<name>[a-z0-9][a-z0-9._/-]*):(?<tag>[A-Za-z0-9][A-Za-z0-9._-]*)"
            + "@(?<digest>sha256:[0-9a-f]{64})$"
    );

    /**
     * Whether a reference names an image by its tag and its digest.
     *
     * @param reference the image reference as written
     * @return whether the reference is pinned
     */
    public static boolean pins(CharSequence reference) {
        return PATTERN.matcher(reference).matches();
    }
}
