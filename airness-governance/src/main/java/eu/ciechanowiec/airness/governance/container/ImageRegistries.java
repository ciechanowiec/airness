package eu.ciechanowiec.airness.governance.container;

import java.util.function.Function;

/**
 * The image registries one run shares between its reports, so that a question one report asked is not asked again
 * for another.
 *
 * <p>An image goes to the registry its name starts with, or to Docker Hub when its name starts with no host, and
 * every answer is kept for the rest of the run.
 */
public final class ImageRegistries {

    private final ImageRegistry registry;

    /**
     * Reads the public Docker Hub, and every other registry over HTTPS at the host an image names.
     */
    public ImageRegistries() {
        this(RegistryTags.HUB);
    }

    ImageRegistries(String hub) {
        this(hub, host -> new RegistryTags("https://" + host));
    }

    ImageRegistries(String hub, Function<String, ImageRegistry> hosted) {
        this.registry = new CachedRegistry(new DockerHub(hub), hosted);
    }

    // The registries as one registry that asks each question once.
    ImageRegistry registry() {
        return this.registry;
    }
}
