package eu.ciechanowiec.airness.governance.container;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

/**
 * A named image carries both the reference a file writes and the place that writes it.
 */
class NamedImageTest {

    private static final String REFERENCE = "postgres:18.1";
    private static final String LOCATION = "compose.yaml:3 (service db)";

    @Test
    void refusesAReferenceOrALocationThatIsBlank() {
        NamedImage named = new NamedImage(REFERENCE, LOCATION);

        assertAll(
            () -> assertEquals(REFERENCE, named.reference()),
            () -> assertEquals(LOCATION, named.location()),
            () -> assertThrows(IllegalArgumentException.class, () -> new NamedImage(" ", LOCATION)),
            () -> assertThrows(IllegalArgumentException.class, () -> new NamedImage(REFERENCE, ""))
        );
    }
}
