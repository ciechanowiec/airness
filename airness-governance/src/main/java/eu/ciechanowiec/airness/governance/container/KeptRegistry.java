package eu.ciechanowiec.airness.governance.container;

import eu.ciechanowiec.airness.governance.PublisherAnswers;
import java.util.List;

/**
 * A registry whose last answers stand in while it cannot be read, as {@link PublisherAnswers} describes.
 *
 * <p>A refusal is an answer about the image, so nothing stands in for it.
 */
final class KeptRegistry implements ImageRegistry {

    private static final String HUB = "hub.docker.com";
    private static final String LINE = "\n";

    private final ImageRegistry registry;
    private final PublisherAnswers answers;

    /**
     * Keeps the answers of one registry.
     *
     * @param registry the registry
     * @param answers  the answers kept on this machine
     */
    KeptRegistry(ImageRegistry registry, PublisherAnswers answers) {
        this.registry = registry;
        this.answers = answers;
    }

    @Override
    public List<String> tags(DockerReference image) {
        return this.answers.answer(tagsOf(image), () -> String.join(LINE, this.registry.tags(image))).lines().toList();
    }

    @Override
    public String digest(DockerReference image, String tag) {
        return this.answers.answer(tagsOf(image) + '/' + tag, () -> this.registry.digest(image, tag));
    }

    // The address an answer is kept under, whichever address of the registry gave it.
    private static String tagsOf(DockerReference image) {
        return "https://" + image.host().orElse(HUB) + '/' + image.namespace() + '/' + image.repository() + "/tags";
    }
}
