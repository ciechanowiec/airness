package eu.ciechanowiec.airness.governance.container;

import java.util.Optional;
import java.util.regex.Matcher;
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

    private static final String DOCKER = "docker.io/";
    private static final String REGISTRY = "registry-1.docker.io/";
    private static final String OFFICIAL_NAMESPACE = "library";

    static DockerReference from(DeclaredContainerImage declared) {
        Matcher matched = DigestPin.PATTERN.matcher(declared.reference());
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
     * The parts the registry API names an image a project writes by, read from its one spelling.
     *
     * <p>An official Docker Hub image keeps its name alone, which the API serves under {@code library}. Another
     * registry keeps its host first, and the path after it, which may hold one segment, is the repository.
     *
     * @param reference the reference as the project wrote it
     * @param tag       the tag it names
     * @return the image, with no owning property
     */
    static DockerReference of(ImageReference reference, String tag) {
        String name = reference.repository();
        int slash = name.indexOf('/');
        boolean hosted = slash > 0 && ImageReference.isHost(name.substring(0, slash));
        String path = hosted ? name.substring(slash + 1) : name;
        int separator = path.indexOf('/');
        String namespace = separator >= 0 ? path.substring(0, separator) : rootNamespace(hosted);
        return new DockerReference(
            "", name, namespace, path.substring(separator + 1), tag, reference.digest().orElse("")
        );
    }

    /**
     * The registry host the name starts with, when the image is not on Docker Hub.
     *
     * @return the host, or nothing for a Docker Hub image
     */
    Optional<String> host() {
        return Optional.of(this.name.substring(0, Math.max(0, this.name.indexOf('/'))))
            .filter(ImageReference::isHost)
            .filter(host -> Stream.of(DOCKER, REGISTRY).noneMatch(alias -> alias.equals(host + '/')));
    }

    String tagged() {
        return this.name + ':' + this.tag;
    }

    String pinned(String heldTag, String heldDigest) {
        return this.name + ':' + heldTag + '@' + heldDigest;
    }

    // A one-segment name is an official image on Docker Hub, and a repository at the root of any other registry.
    private static String rootNamespace(boolean hosted) {
        return hosted ? "" : OFFICIAL_NAMESPACE;
    }

    // The repository path the registry API names: the name without Docker Hub's aliases or another host.
    private static String path(String name) {
        String prefix = Stream.of(DOCKER, REGISTRY)
            .filter(name::startsWith)
            .findFirst()
            .orElse("");
        String path = name.substring(prefix.length());
        int slash = path.indexOf('/');
        boolean hosted = prefix.isEmpty() && slash > 0 && ImageReference.isHost(path.substring(0, slash));
        return hosted ? path.substring(slash + 1) : path;
    }
}
