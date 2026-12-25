package eu.ciechanowiec.airness.governance.container;

import eu.ciechanowiec.airness.governance.PublisherAnswers;
import java.util.function.Function;

/**
 * The image registries one run shares between its reports, so that a question one report asked is not asked again
 * for another.
 *
 * <p>An image goes to the registry its name starts with, or to Docker Hub when its name starts with no host, and
 * every answer is kept for the rest of the run. The public registries also keep it for later runs, as
 * {@link PublisherAnswers} describes.
 */
public final class ImageRegistries {

    private final ImageRegistry registry;

    /**
     * Reads the public registries with the answers kept in the account's home folder.
     */
    public ImageRegistries() {
        this(PublisherAnswers.inHome());
    }

    /**
     * Reads the public Docker Hub, and every other registry over HTTPS at the host an image names.
     *
     * @param answers the last answers, which stand in for a registry that cannot be read
     */
    public ImageRegistries(PublisherAnswers answers) {
        this(
            new KeptRegistry(new DockerHub(RegistryTags.HUB), answers),
            host -> new KeptRegistry(new RegistryTags("https://" + host), answers)
        );
    }

    ImageRegistries(String hub) {
        this(hub, host -> new RegistryTags("https://" + host));
    }

    ImageRegistries(String hub, Function<String, ImageRegistry> hosted) {
        this(new DockerHub(hub), hosted);
    }

    private ImageRegistries(ImageRegistry hub, Function<String, ImageRegistry> hosted) {
        this.registry = new CachedRegistry(hub, hosted);
    }

    // The registries as one registry that asks each question once.
    ImageRegistry registry() {
        return this.registry;
    }
}
