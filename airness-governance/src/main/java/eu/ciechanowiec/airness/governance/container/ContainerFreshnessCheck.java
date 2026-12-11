package eu.ciechanowiec.airness.governance.container;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/**
 * Reports newer stable tags and changed tag digests for Airness-owned container images.
 *
 * <p>Both outcomes are informational. A container update has no failure threshold: failure remains
 * reserved for a malformed declaration or a registry response that cannot establish what is current.
 */
public final class ContainerFreshnessCheck {

    private final int scanned;
    private final List<String> updates;
    private final List<String> drifts;

    /**
     * Reads every declared image from its registry: Docker Hub, or the host its name starts with.
     *
     * @param declarations digest-pinned image declarations
     */
    public ContainerFreshnessCheck(Collection<DeclaredContainerImage> declarations) {
        this(declarations, new ImageRegistries());
    }

    /**
     * Reads every declared image through registries the run shares, so an image read for another report is not
     * read again.
     *
     * @param declarations digest-pinned image declarations
     * @param registries   the registries of the run
     */
    public ContainerFreshnessCheck(Collection<DeclaredContainerImage> declarations, ImageRegistries registries) {
        List<Inspection> inspected = declarations.stream()
            .map(DockerReference::from)
            .map(image -> inspect(image, registries.registry()))
            .toList();
        this.scanned = inspected.size();
        this.updates = inspected.stream().map(Inspection::update).flatMap(Optional::stream).toList();
        this.drifts = inspected.stream().map(Inspection::drift).flatMap(Optional::stream).toList();
    }

    ContainerFreshnessCheck(Collection<DeclaredContainerImage> declarations, String registry) {
        this(declarations, new ImageRegistries(registry));
    }

    ContainerFreshnessCheck(
        Collection<DeclaredContainerImage> declarations, String registry, Function<String, ImageRegistry> hosted
    ) {
        this(declarations, new ImageRegistries(registry, hosted));
    }

    /**
     * How many image declarations were checked.
     *
     * @return checked image count
     */
    public int scanned() {
        return this.scanned;
    }

    /**
     * Every newer stable tag, with the digest that can replace the current pin.
     *
     * @return informational update lines
     */
    public List<String> updates() {
        return List.copyOf(this.updates);
    }

    /**
     * Every declared tag whose registry digest differs from the immutable pin.
     *
     * @return informational tag-drift lines
     */
    public List<String> drifts() {
        return List.copyOf(this.drifts);
    }

    private static Inspection inspect(DockerReference image, ImageRegistry registry) {
        DockerTag current = DockerTag.from(image.tag()).orElseThrow(
            () -> new IllegalStateException("Container image tag is not a stable numeric version: " + image.tag())
        );
        List<DockerTag> candidates = registry.tags(image).stream()
            .map(DockerTag::from)
            .flatMap(Optional::stream)
            .filter(current::sameScheme)
            .toList();
        DockerTag latest = candidates.stream()
            .max(DockerTag::compareVersion)
            .orElseThrow(() -> new IllegalStateException("The registry returned no stable tags for " + image.name()));
        String currentDigest = registry.digest(image, image.tag());
        return new Inspection(
            update(image, current, latest, registry),
            drift(image, currentDigest)
        );
    }

    private static Optional<String> update(
        DockerReference image, DockerTag current, DockerTag latest, ImageRegistry registry
    ) {
        if (current.compareVersion(latest) >= 0) {
            return Optional.empty();
        }
        String latestDigest = registry.digest(image, latest.raw());
        return Optional.of(
            image.property() + " " + image.pinned(image.tag(), image.digest())
                + " -> " + image.pinned(latest.raw(), latestDigest)
        );
    }

    private static Optional<String> drift(DockerReference image, String currentDigest) {
        if (image.digest().equals(currentDigest)) {
            return Optional.empty();
        }
        return Optional.of(
            image.property() + " " + image.tagged() + " is pinned to " + image.digest()
                + " but now resolves to " + currentDigest
        );
    }

    private record Inspection(Optional<String> update, Optional<String> drift) {
    }
}
