package eu.ciechanowiec.airness.maven.toolchain;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

/**
 * A browser the Playwright of this plugin drives, as the {@code browsers.json} of its driver names it.
 *
 * <p>The toolchain manifest names each browser it pins as Playwright does, {@code chromium} and
 * {@code chromium-headless-shell}, so a browser's release is the one this Playwright starts, and its revision names
 * the directory Playwright looks for it in.
 *
 * @param version  the browser's own release, such as {@code 159.0.8154.6}
 * @param revision the Playwright revision of the browser, such as {@code 1255}
 */
public record PlaywrightBrowser(String version, String revision) {

    private static final String RESOURCE = "/driver/package/browsers.json";

    /**
     * The browser of a name the Playwright of this plugin drives.
     *
     * @param name the browser, such as {@code chromium}
     * @return the browser, empty when this Playwright drives none of that name
     * @throws IllegalStateException when the plugin carries no Playwright driver
     * @throws UncheckedIOException  when the driver's listing cannot be read
     */
    public static Optional<PlaywrightBrowser> named(String name) {
        return listed(PlaywrightBrowser.class.getResourceAsStream(RESOURCE), name);
    }

    /**
     * The browser of a name a {@code browsers.json} lists.
     *
     * @param listing the {@code browsers.json}, absent when the plugin carries none
     * @param name    the browser
     * @return the browser, empty when the listing names none of that name
     * @throws IllegalStateException when there is no listing
     * @throws UncheckedIOException  when the listing cannot be read
     */
    static Optional<PlaywrightBrowser> listed(@Nullable InputStream listing, String name) {
        try (
            InputStream input = Optional.ofNullable(listing).orElseThrow(
                () -> new IllegalStateException("The plugin carries no Playwright driver with " + RESOURCE)
            )
        ) {
            return new ObjectMapper().readTree(input).path("browsers").valueStream()
                .filter(browser -> name.equals(browser.path("name").asText()))
                .filter(browser -> browser.path("browserVersion").isTextual() && browser.path("revision").isTextual())
                .map(
                    browser -> new PlaywrightBrowser(
                        browser.path("browserVersion").asText(), browser.path("revision").asText()
                    )
                ).findFirst();
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not read the Playwright browser listing " + RESOURCE, exception);
        }
    }
}
