package eu.ciechanowiec.airness.maven.report;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.PlaywrightException;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URL;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import lombok.experimental.UtilityClass;

/**
 * The report renderer's browser cache, isolated from other {@link Playwright} installations and versions.
 */
@UtilityClass
public final class ReportBrowser {

    /**
     * What installs the browser, which every failure to start it names.
     */
    static final String REPAIR
        = "install its pinned browser with mvn airness:report-browser-install and the Chromium system libraries";

    private static final String METADATA = "/META-INF/maven/com.microsoft.playwright/playwright/pom.properties";
    private static final double TIMEOUT = 60_000;

    /**
     * The environment that points {@link Playwright} at the browser the report renderer installs, with downloads turned
     * off.
     *
     * @return the environment variables
     */
    public static Map<String, String> environment() {
        Path directory = Path.of(System.getProperty("user.home"), ".cache", "airness", "report-browser", version());
        return Map.of(
            "PLAYWRIGHT_BROWSERS_PATH", directory.toAbsolutePath().normalize().toString(),
            "PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1"
        );
    }

    /**
     * Why the browser cannot print a report, found by starting it as the renderer does.
     *
     * @param environment the browser cache to start it from, as {@link #environment()} names it
     * @return the problem, empty when the browser starts
     */
    static List<String> problems(Map<String, String> environment) {
        try (
            Playwright playwright = Playwright.create(new Playwright.CreateOptions().setEnv(environment));
            Browser _ = playwright.chromium().launch(new BrowserType.LaunchOptions().setTimeout(TIMEOUT))
        ) {
            return List.of();
        } catch (PlaywrightException _) {
            return List.of(
                "The compliance report browser does not start, so Extended verification would fail when it "
                    + "prints the report; " + REPAIR
            );
        }
    }

    private static String version() {
        URL metadata = Optional.ofNullable(Playwright.class.getResource(METADATA))
            .orElseThrow(() -> new IllegalStateException("Missing pinned Playwright metadata"));
        try (InputStream stream = metadata.openStream()) {
            Properties properties = new Properties();
            properties.load(stream);
            return Objects.requireNonNull(properties.getProperty("version"), "Missing pinned Playwright version");
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not read pinned Playwright metadata", exception);
        }
    }
}
