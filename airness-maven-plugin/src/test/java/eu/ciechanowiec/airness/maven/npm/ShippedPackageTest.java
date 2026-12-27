package eu.ciechanowiec.airness.maven.npm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import eu.ciechanowiec.airness.maven.NpmFixture;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.apache.maven.plugin.logging.SystemStreamLog;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The product ships the npm packages a member reaches through its dependencies and this host installed, and an
 * absent inventory fails unless the build skips the gate that writes it.
 */
class ShippedPackageTest {

    @TempDir
    private Path directory;

    @Test
    void shipsTheInstalledProductionPackagesWithTheirLicenseFiles() {
        assertEquals(
            List.of(
                new ShippedPackage(
                    "web", "left-pad", "1.3.0", "pkg:npm/left-pad@1.3.0", "SSPL-1.0",
                    Map.of("LICENSE", "The left-pad license text."),
                    new ShippedPackage.Edges(true, List.of("pkg:npm/%40scope/kit@2.0.0"))
                )
            ),
            ShippedPackage.of(NpmFixture.module(this.directory, true), false, new SystemStreamLog())
        );
    }

    @Test
    void readsAnInventoryAGateWroteEvenInABuildThatSkipsTests() {
        assertEquals(
            List.of("left-pad"),
            ShippedPackage.of(NpmFixture.module(this.directory, true), true, new SystemStreamLog()).stream()
                .map(ShippedPackage::name).toList(),
            "a module that builds its frontend with node-run writes the inventory under -DskipTests too"
        );
    }

    @Test
    void passesOverAnAbsentInventoryOnlyInABuildThatSkipsTheGateWritingIt() {
        assertEquals(
            List.of(), ShippedPackage.of(NpmFixture.module(this.directory, false), true, new SystemStreamLog())
        );
        assertThrows(
            IllegalStateException.class,
            () -> ShippedPackage.of(NpmFixture.module(this.directory, false), false, new SystemStreamLog())
        );
    }
}
