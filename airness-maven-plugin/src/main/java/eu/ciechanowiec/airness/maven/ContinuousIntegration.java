package eu.ciechanowiec.airness.maven;

import java.util.Map;
import lombok.experimental.UtilityClass;

/**
 * Whether a CI system runs the build, which every common one announces by setting {@code CI} to {@code true}.
 */
@UtilityClass
public final class ContinuousIntegration {

    /**
     * Reads the announcement.
     *
     * @param environment the environment variables of the build
     * @return whether a CI system runs the build
     */
    public static boolean runs(Map<String, String> environment) {
        return "true".equalsIgnoreCase(environment.getOrDefault("CI", ""));
    }
}
