package eu.ciechanowiec.airness.maven.report;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.PlaywrightException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.experimental.UtilityClass;

/**
 * The browser the report renderer starts, the Chromium the toolchain installs, which {@link Playwright} finds in the
 * directory {@code PLAYWRIGHT_BROWSERS_PATH} names.
 */
@UtilityClass
public final class ReportBrowser {

    /**
     * What provides the browser, which every failure to start it names.
     */
    static final String REPAIR = "run the build with the toolchain, through sh .airness/toolchain.sh run mvn or in the"
        + " dev container, whose Chromium the toolchain installs, and on Linux outside the dev container with the"
        + " Chromium system libraries";

    private static final String BROWSERS = "PLAYWRIGHT_BROWSERS_PATH";
    private static final double TIMEOUT = 60_000;

    /**
     * The environment that points {@link Playwright} at the browser the toolchain installs, with downloads turned
     * off.
     *
     * @return the environment variables
     */
    public static Map<String, String> environment() {
        return environment(System.getenv());
    }

    /**
     * The environment that points {@link Playwright} at the browser the toolchain installs, with downloads turned
     * off.
     *
     * @param inherited the environment the build runs in, whose {@code PLAYWRIGHT_BROWSERS_PATH} the toolchain set
     * @return the environment variables
     */
    static Map<String, String> environment(Map<String, String> inherited) {
        Map<String, String> environment = new HashMap<>(Map.of("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1"));
        Optional.ofNullable(inherited.get(BROWSERS)).filter(directory -> !directory.isEmpty())
            .ifPresent(directory -> environment.put(BROWSERS, directory));
        return Map.copyOf(environment);
    }

    /**
     * Why the browser cannot print a report, found by starting it as the renderer does.
     *
     * @param environment the environment to start it in, as {@link #environment()} names it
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
}
