package eu.ciechanowiec.airness.governance.asset;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * A managed asset is named by a canonical, repository-relative path, and any other shape is refused with the reason.
 */
class ManagedAssetTest {

    @Test
    void rejectsEveryNonCanonicalManagedAssetShape() {
        // The bare root is here because it has no name at index zero. The canonical test used to ask for
        // one before the unsafe test had ruled the path out, so the refusal arrived as a bare exception
        // carrying none of the explanation. The message is asserted for the same reason: the type alone
        // cannot tell the intended refusal from an accident on the way to it.
        List<String> paths = List.of("", "nested\\file", "/absolute", "nested/../file", "/");
        assertAll(
            paths.stream().map(
                path -> () -> assertEquals(
                    "Managed asset path must be canonical and repository-relative: " + path,
                    assertThrows(
                        IllegalArgumentException.class,
                        () -> new ManagedAsset(path, AssetPolicy.PINNED)
                    ).getMessage()
                )
            )
        );
    }
}
