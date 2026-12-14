package eu.ciechanowiec.airness.maven.toolchain;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/**
 * A build the toolchain check refuses closes under a line that names that check, rather than under the line other
 * preflight checks share.
 */
class ToolchainMojoTest {

    @Test
    void closesARefusalWithTheToolchainItDepartsFrom() {
        assertEquals(
            "The toolchain check refused the build (2 problem(s), each printed above with its repair)",
            new ToolchainMojo().summary(2)
        );
    }
}
