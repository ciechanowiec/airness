package eu.ciechanowiec.airness.governance.dependency;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The versions a repository's metadata lists are read without the empty elements it may hold.
 */
class MavenMetadataTest {

    @Test
    void metadataDropsEmptyVersionElements() {
        assertEquals(
            List.of("1.0.0"),
            MavenMetadata.versions("<metadata><version> </version><version>1.0.0</version></metadata>")
        );
    }
}
