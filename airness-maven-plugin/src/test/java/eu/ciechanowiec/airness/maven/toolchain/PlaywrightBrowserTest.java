package eu.ciechanowiec.airness.maven.toolchain;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import eu.ciechanowiec.airness.governance.PublisherAnswers;
import eu.ciechanowiec.airness.maven.toolchain.manifest.ToolchainManifest;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * A browser is read from the listing of the Playwright driver, and the toolchain manifest pins each browser at the
 * release and revision the Playwright of this plugin drives, so a Playwright upgrade without the browser it starts
 * fails here rather than in the first report a build prints.
 */
class PlaywrightBrowserTest {

    private static final String CHROMIUM = "chromium";

    private static final String LISTING = """
        {"browsers": [
          {"name": "chromium", "revision": "1255", "browserVersion": "159.0.8154.6"},
          {"name": "ffmpeg", "revision": "1013"},
          {"name": "firefox", "revision": "1572", "browserVersion": "159.0"},
          {"name": "webkit", "browserVersion": "27.2"}
        ]}
        """;

    @Test
    void readsTheReleaseAndRevisionOfABrowserTheListingNames() {
        assertAll(
            () -> assertEquals(Optional.of(new PlaywrightBrowser("159.0.8154.6", "1255")), listed(CHROMIUM)),
            () -> assertEquals(Optional.empty(), listed("ffmpeg"), "a download with no browser release is no browser"),
            () -> assertEquals(
                Optional.empty(), listed("webkit"), "a browser with no revision is none Playwright starts"
            ),
            () -> assertEquals(Optional.empty(), listed("firefox-beta"))
        );
    }

    @Test
    void failsWithoutAListingOrOnOneItCannotRead() {
        InputStream broken = new ByteArrayInputStream("not json".getBytes(UTF_8));
        assertAll(
            () -> assertThrows(IllegalStateException.class, () -> PlaywrightBrowser.listed(null, CHROMIUM)),
            () -> assertThrows(UncheckedIOException.class, () -> PlaywrightBrowser.listed(broken, CHROMIUM))
        );
    }

    @Test
    void pinsEveryBrowserAtTheReleaseAndRevisionThePluginsPlaywrightDrives() {
        ToolchainManifest manifest = ToolchainManifest.shipped();
        List<String> browsers = manifest.tools().stream().filter(tool -> manifest.revision(tool).isPresent()).toList();
        assertFalse(browsers.isEmpty(), "the manifest pins the browser that prints the compliance report");
        assertAll(
            browsers.stream().map(
                tool -> () -> assertEquals(
                    PlaywrightBrowser.named(tool),
                    Optional.of(new PlaywrightBrowser(manifest.version(tool), manifest.revision(tool).orElseThrow())),
                    tool + " follows the Playwright of the plugin; move it with mvn airness:toolchain-refresh"
                )
            )
        );
    }

    @Test
    void listsABrowserAtTheReleaseThePluginsPlaywrightDrives() {
        assertEquals(
            List.of(PlaywrightBrowser.named(CHROMIUM).orElseThrow().version()),
            ReleaseSources.published(PublisherAnswers.inHome()).releases(CHROMIUM, "1.0.0")
        );
    }

    private static Optional<PlaywrightBrowser> listed(String name) {
        return PlaywrightBrowser.listed(new ByteArrayInputStream(LISTING.getBytes(UTF_8)), name);
    }
}
