package eu.ciechanowiec.airness.maven.scanner;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URL;
import java.util.Optional;
import java.util.Properties;
import lombok.experimental.UtilityClass;

/**
 * Reads the pins embedded by the producer build, independently of a consumer's effective properties.
 */
@UtilityClass
public final class ScannerTools {

    private static final String RESOURCE = "/eu/ciechanowiec/airness/scanners/tools.properties";

    /**
     * The image a scanner runs in, as the pins Airness packages name it.
     *
     * @param tool the scanner
     * @return the pinned image
     * @throws UncheckedIOException when the pins cannot be read
     */
    public static String image(String tool) {
        return pin(tool);
    }

    /**
     * What the pins Airness packages name for a scanner or for what it scans with.
     *
     * @param tool the scanner, or what it scans with
     * @return the pin
     * @throws UncheckedIOException when the pins cannot be read
     */
    static String pin(String tool) {
        URL resource = Optional.ofNullable(ScannerTools.class.getResource(RESOURCE))
            .orElseThrow(() -> new IllegalStateException("Missing packaged scanner pins"));
        try (InputStream input = resource.openStream()) {
            Properties pins = new Properties();
            pins.load(input);
            return pin(pins, tool);
        } catch (IOException exception) {
            throw new UncheckedIOException("Cannot read packaged scanner pins", exception);
        }
    }

    /**
     * What the given pins name for a scanner or for what it scans with.
     *
     * @param pins the pins
     * @param tool the scanner, or what it scans with
     * @return the pin
     */
    static String pin(Properties pins, String tool) {
        return Optional.ofNullable(pins.getProperty(tool))
            .filter(value -> !value.contains("${"))
            .orElseThrow(() -> new IllegalArgumentException("Unknown or unpinned scanner " + tool));
    }
}
