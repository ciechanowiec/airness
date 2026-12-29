package eu.ciechanowiec.airness.maven.scanner;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The templates are pinned by a release and its full commit, and a newer release is offered as an update.
 */
class NucleiTemplatesTest {

    private static final String COMMIT = "0123456789abcdef0123456789abcdef01234567";
    private static final NucleiTemplates PINNED = NucleiTemplates.of("v10.5.5@" + COMMIT);

    @Test
    void readsTheReleaseAndTheCommitTheHarnessPins() {
        assertAll(
            () -> assertEquals(new NucleiTemplates("10.5.5", COMMIT), PINNED),
            () -> assertEquals(COMMIT.length(), NucleiTemplates.pinned().commit().length())
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {"v10.5.5", "v10.5.5@7d56adf", COMMIT, "main@" + COMMIT})
    void refusesAPinWithoutAReleaseOrAFullCommit(String pin) {
        assertThrows(IllegalArgumentException.class, () -> NucleiTemplates.of(pin));
    }

    @Test
    void offersTheNewestReleaseThatIsNewerThanThePin() {
        assertAll(
            () -> assertEquals(
                Optional.of("nuclei.templates v10.5.5 -> v10.5.10"),
                PINNED.update(List.of("10.5.9", "10.5.10", "10.5.5"))
            ),
            () -> assertEquals(Optional.empty(), PINNED.update(List.of("10.5.5", "10.5.4")))
        );
    }
}
