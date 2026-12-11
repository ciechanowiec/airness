package eu.ciechanowiec.airness.governance.container;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * One run asks each registry each question once: a catalogue, a digest and a refusal are kept for the rest of the
 * run, and an image goes to the registry its name starts with.
 */
class ImageRegistriesTest {

    private static final String DIGEST = "sha256:" + "1".repeat(64);
    private static final String TAG = "7.2.5";

    @Test
    void readsACatalogueAndADigestOnce() {
        try (LocalRegistry registry = new LocalRegistry().holding("library/redis", Map.of(TAG, DIGEST))) {
            ImageRegistry registries = registry.registries().registry();
            DockerReference image = DockerReference.of(ImageReference.parse("redis:" + TAG), TAG);
            DockerReference spelled = DockerReference.of(
                ImageReference.parse("docker.io/library/redis:" + TAG), TAG
            );

            assertEquals(List.of(TAG), registries.tags(image));
            assertEquals(List.of(TAG), registries.tags(spelled));
            assertEquals(DIGEST, registries.digest(image, TAG));
            assertEquals(DIGEST, registries.digest(spelled, TAG));

            assertEquals(
                List.of(
                    "GET /v2/namespaces/library/repositories/redis/tags",
                    "GET /v2/namespaces/library/repositories/redis/tags/" + TAG
                ),
                registry.requests()
            );
        }
    }

    @Test
    void keepsARefusalAndRaisesItEachTimeItIsAsked() {
        try (LocalRegistry registry = new LocalRegistry()) {
            ImageRegistry registries = registry.registries().registry();
            DockerReference image = DockerReference.of(ImageReference.parse("ghcr.io/private/tool:1.0.0"), "1.0.0");

            assertThrows(RegistryRefusalException.class, () -> registries.tags(image));
            assertThrows(RegistryRefusalException.class, () -> registries.tags(image));

            assertEquals(List.of("GET /v2/private/tool/tags/list"), registry.requests());
        }
    }

    @Test
    void sendsAnImageToTheRegistryItsNameStartsWithAndAsksEachHostOnce() {
        try (
            LocalRegistry registry = new LocalRegistry()
                .holding("example/one", Map.of("1.0.0", DIGEST))
                .holding("example/two", Map.of("2.0.0", DIGEST))
        ) {
            List<String> hosts = new ArrayList<>();
            ImageRegistry registries = new ImageRegistries(
                "http://127.0.0.1:1", host -> {
                    hosts.add(host);
                    return new RegistryTags(registry.origin());
                }
            ).registry();

            registries.tags(DockerReference.of(ImageReference.parse("ghcr.io/example/one:1.0.0"), "1.0.0"));
            registries.tags(DockerReference.of(ImageReference.parse("ghcr.io/example/two:2.0.0"), "2.0.0"));

            assertEquals(List.of("ghcr.io"), hosts);
        }
    }

    @Test
    void asksEveryQuestionOfTheDefaultRegistriesOnceToo() {
        assertInstanceOf(CachedRegistry.class, new ImageRegistries().registry());
    }
}
