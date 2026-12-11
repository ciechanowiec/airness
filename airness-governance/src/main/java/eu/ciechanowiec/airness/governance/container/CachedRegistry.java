package eu.ciechanowiec.airness.governance.container;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Every registry one run asks about images, each question asked once.
 *
 * <p>An image goes to the registry its name starts with, or to Docker Hub when its name starts with no host. The
 * catalogue of a repository and the digest of a tag are kept for the rest of the run once read, so an image the
 * harness owns and the project names too, or an image three files name, costs one catalogue. A refusal is kept
 * the same way, since the registry answers the next question about that repository alike. A failure is not kept:
 * it ends the run.
 */
final class CachedRegistry implements ImageRegistry {

    private final ImageRegistry hub;
    private final Function<String, ImageRegistry> hosted;
    private final Map<String, ImageRegistry> hosts;
    private final Map<String, Answer<List<String>>> catalogues;
    private final Map<String, Answer<String>> digests;

    CachedRegistry(ImageRegistry hub, Function<String, ImageRegistry> hosted) {
        this.hub = hub;
        this.hosted = hosted;
        this.hosts = new ConcurrentHashMap<>();
        this.catalogues = new ConcurrentHashMap<>();
        this.digests = new ConcurrentHashMap<>();
    }

    @Override
    public List<String> tags(DockerReference image) {
        return this.catalogues.computeIfAbsent(key(image), _ -> answer(() -> this.registry(image).tags(image))).get();
    }

    @Override
    public String digest(DockerReference image, String tag) {
        return this.digests.computeIfAbsent(
            key(image) + ':' + tag, _ -> answer(() -> this.registry(image).digest(image, tag))
        ).get();
    }

    private ImageRegistry registry(DockerReference image) {
        return image.host().map(host -> this.hosts.computeIfAbsent(host, this.hosted)).orElse(this.hub);
    }

    private static String key(DockerReference image) {
        return image.host().orElse("") + '/' + image.namespace() + '/' + image.repository();
    }

    private static <T> Answer<T> answer(Supplier<T> question) {
        try {
            return new Answer<>(Optional.of(question.get()), Optional.empty());
        } catch (RegistryRefusalException exception) {
            return new Answer<>(Optional.empty(), Optional.of(exception));
        }
    }

    // What a registry said: a value, or the refusal it gave, which is raised again each time it is asked for.
    private record Answer<T>(Optional<T> value, Optional<RegistryRefusalException> refusal) {

        T get() {
            return this.value.orElseThrow(() -> new RegistryRefusalException(this.refusal.orElseThrow().reason()));
        }
    }
}
