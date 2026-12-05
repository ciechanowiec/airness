package eu.ciechanowiec.airness.governance.notices;

import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;

/**
 * The canonical text of every license the allowlist admits, bundled with the harness.
 *
 * <p>Many components carry no license file of their own, as many Apache-2.0 archives do, yet the license still
 * asks that whoever receives the component receives its text. The bundled text answers for them. A license with no
 * text, such as a dedication to the public domain, is listed as such rather than left without one by accident.
 */
@UtilityClass
public final class LicenseTexts {

    private static final String ROOT = "/eu/ciechanowiec/airness/notices/texts/";
    private static final Pattern UNSAFE = Pattern.compile("[^A-Za-z0-9.+-]");
    private static final Set<String> TEXTLESS = textless();

    /**
     * The canonical text of an admitted license.
     *
     * @param license an identifier the allowlist admits
     * @return the text, empty for a license that has none
     * @throws IllegalStateException when the harness bundles no text for the license and does not list it as
     *                               textless
     */
    public static Optional<String> of(String license) {
        if (TEXTLESS.contains(license)) {
            return Optional.empty();
        }
        return Optional.of(
            read(ROOT + UNSAFE.matcher(license).replaceAll("_") + ".txt").orElseThrow(
                () -> new IllegalStateException("The harness bundles no text for the admitted license " + license)
            )
        );
    }

    private static Set<String> textless() {
        return Set.copyOf(read(ROOT + "textless.txt").orElseThrow().strip().lines().map(String::strip).toList());
    }

    private static Optional<String> read(String resource) {
        return Optional.ofNullable(LicenseTexts.class.getResource(resource)).map(LicenseTexts::text);
    }

    @SneakyThrows
    private static String text(URL resource) {
        try (InputStream stream = resource.openStream()) {
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
