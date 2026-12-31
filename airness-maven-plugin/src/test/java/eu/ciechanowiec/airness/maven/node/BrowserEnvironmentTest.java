package eu.ciechanowiec.airness.maven.node;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * A node gate starts the browser the toolchain installed and never downloads another.
 */
class BrowserEnvironmentTest {

    @Test
    void pointsAtTheBrowserOfTheToolchain() {
        assertEquals(
            Map.of("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1", "PLAYWRIGHT_BROWSERS_PATH", "/tools/browsers"),
            BrowserEnvironment.environment(Map.of("PLAYWRIGHT_BROWSERS_PATH", "/tools/browsers", "HOME", "/home/ada"))
        );
    }

    @Test
    void namesNoDirectoryWhereTheToolchainSetNone() {
        Map<String, String> bare = Map.of("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1");
        assertEquals(bare, BrowserEnvironment.environment(Map.of()));
        assertEquals(bare, BrowserEnvironment.environment(Map.of("PLAYWRIGHT_BROWSERS_PATH", "")));
    }
}
