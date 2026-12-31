package eu.ciechanowiec.airness.maven.node;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import lombok.experimental.UtilityClass;

/**
 * Where the browser the toolchain installs is found, for the gates of a node project that start one of their own.
 */
@UtilityClass
final class BrowserEnvironment {

    private static final String BROWSERS = "PLAYWRIGHT_BROWSERS_PATH";

    /**
     * The environment that points Playwright at the browser the toolchain installs, with downloads turned
     * off.
     *
     * @return the environment variables
     */
    static Map<String, String> environment() {
        return environment(System.getenv());
    }

    /**
     * The environment that points Playwright at the browser the toolchain installs, with downloads turned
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
}
