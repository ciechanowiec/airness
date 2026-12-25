package eu.ciechanowiec.airness.governance.container;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import eu.ciechanowiec.airness.governance.PublisherAnswers;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The last tags and digest of an image stand in while its registry fails, and never for a refusal.
 */
class KeptRegistryTest {

    private static final String DIGEST = "sha256:" + "1".repeat(64);
    private static final String TAG = "7.2.5";
    private static final DockerReference IMAGE = DockerReference.of(ImageReference.parse("redis:" + TAG), TAG);

    @TempDir
    private Path home;

    @Test
    void answersFromTheLastRunWhileTheRegistryFails() {
        PublisherAnswers answers = PublisherAnswers.in(this.home);
        try (LocalRegistry registry = new LocalRegistry().holding("library/redis", Map.of(TAG, DIGEST))) {
            ImageRegistry kept = new KeptRegistry(new DockerHub(registry.origin()), answers);
            assertEquals(List.of(TAG), kept.tags(IMAGE));
            assertEquals(DIGEST, kept.digest(IMAGE, TAG));
            registry.failing();
            assertAll(
                () -> assertEquals(List.of(TAG), kept.tags(IMAGE)),
                () -> assertEquals(DIGEST, kept.digest(IMAGE, TAG)),
                () -> assertEquals(2, answers.standIns().size(), "the build warns about both")
            );
        }
    }

    @Test
    void neverAnswersForARegistryThatRefusesTheReader() {
        PublisherAnswers answers = PublisherAnswers.in(this.home);
        try (
            LocalRegistry open = new LocalRegistry().holding("library/redis", Map.of(TAG, DIGEST));
            LocalRegistry closed = new LocalRegistry()
        ) {
            new KeptRegistry(new DockerHub(open.origin()), answers).tags(IMAGE);
            ImageRegistry refusing = new KeptRegistry(new DockerHub(closed.origin()), answers);
            assertThrows(RegistryRefusalException.class, () -> refusing.tags(IMAGE));
        }
    }
}
