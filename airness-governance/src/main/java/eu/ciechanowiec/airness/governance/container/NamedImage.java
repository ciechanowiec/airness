package eu.ciechanowiec.airness.governance.container;

import java.util.Objects;

/**
 * An image reference the repository writes, and where it writes it.
 *
 * @param reference the reference as written, such as {@code ghcr.io/example/mock:7.0.1}
 * @param location  the file and line that write it, such as {@code compose.yaml:12 (service oidc)}
 */
public record NamedImage(String reference, String location) {

    /**
     * Rejects a reference or a location that names nothing.
     */
    public NamedImage {
        Objects.requireNonNull(reference);
        Objects.requireNonNull(location);
        if (reference.isBlank() || location.isBlank()) {
            throw new IllegalArgumentException("A named image must carry its reference and its location");
        }
    }
}
