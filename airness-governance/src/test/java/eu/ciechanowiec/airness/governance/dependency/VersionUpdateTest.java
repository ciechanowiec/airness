package eu.ciechanowiec.airness.governance.dependency;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.governance.maven.DeclaredCoordinate;
import org.junit.jupiter.api.Test;

/**
 * A version update names the module that owns the coordinate, the coordinate and both versions.
 */
class VersionUpdateTest {

    @Test
    void rendersAnOwnedVersionUpdate() {
        DeclaredCoordinate coordinate = new DeclaredCoordinate("sample", "library", "1.0.0");
        VersionUpdate update = new VersionUpdate(new OwnedCoordinate("sample:app", coordinate), "2.0.0");
        assertEquals("[sample:app] sample:library 1.0.0 -> 2.0.0", update.report());
    }
}
