package eu.ciechanowiec.airness.governance;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * An image reference split into the parts used by its registry API.
 *
 * <p>A name whose first segment is a host other than Docker Hub's, such as {@code ghcr.io/opentofu/opentofu},
 * names an image of that registry, and its namespace and repository are the path after the host.
 */
record DockerReference(
    String property, String name, String namespace, String repository, String tag, String digest
) {

    private static final Pattern PINNED = Pattern.compile(
        "^(?<name>[a-z0-9][a-z0-9._/-]*):(?<tag>[A-Za-z0-9][A-Za-z0-9._-]*)"
            + "@(?<digest>sha256:[0-9a-f]{64})$"
    );
    private static final String DOCKER = "docker.io/";
    private static final String REGISTRY = "registry-1.docker.io/";

    static DockerReference from(DeclaredContainerImage declared) {
        Matcher matched = PINNED.matcher(declared.reference());
        if (!matched.matches()) {
            throw new IllegalArgumentException("Invalid digest-pinned container image: " + declared.reference());
        }
        String name = matched.group("name");
        String path = path(name);
        int separator = path.indexOf('/');
        if (separator < 1 || separator == path.length() - 1) {
            throw new IllegalArgumentException("A container image must name its namespace: " + name);
        }
        return new DockerReference(
            declared.property(), name, path.substring(0, separator), path.substring(separator + 1),
            matched.group("tag"), matched.group("digest")
        );
    }

    /**
     * The registry host the name starts with, when the image is not on Docker Hub.
     *
     * @return the host, or nothing for a Docker Hub image
     */
    Optional<String> host() {
        return Optional.of(this.name.substring(0, Math.max(0, this.name.indexOf('/'))))
            .filter(DockerReference::hosted)
            .filter(host -> Stream.of(DOCKER, REGISTRY).noneMatch(alias -> alias.equals(host + '/')));
    }

    String tagged() {
        return this.name + ':' + this.tag;
    }

    String pinned(String heldTag, String heldDigest) {
        return this.name + ':' + heldTag + '@' + heldDigest;
    }

    // The repository path the registry API names: the name without Docker Hub's aliases or another host.
    private static String path(String name) {
        String prefix = Stream.of(DOCKER, REGISTRY)
            .filter(name::startsWith)
            .findFirst()
            .orElse("");
        String path = name.substring(prefix.length());
        int slash = path.indexOf('/');
        boolean hosted = prefix.isEmpty() && slash > 0 && hosted(path.substring(0, slash));
        return hosted ? path.substring(slash + 1) : path;
    }

    private static boolean hosted(String segment) {
        return segment.contains(".") || segment.contains(":") || "localhost".equals(segment);
    }
}
