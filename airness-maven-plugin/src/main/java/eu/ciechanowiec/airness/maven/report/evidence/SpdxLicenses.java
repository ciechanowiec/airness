package eu.ciechanowiec.airness.maven.report.evidence;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import eu.ciechanowiec.airness.governance.metadata.LicenseCatalogue;
import eu.ciechanowiec.airness.governance.report.LicenseExpression;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;

/**
 * Reads an npm license declaration the way the one license allowlist judges it: by SPDX identifiers only.
 *
 * <p>The allowlist's merges carry the free-text names Maven poms write, such as {@code BSD} or
 * {@code Public domain}. An npm package declares an SPDX expression, and the same text there is ambiguous, so
 * a declaration that names no SPDX license is never matched through a merge: it stays a name no allowlist entry
 * admits. One explicitly reviewed, unambiguous publisher spelling is normalized before admission.
 * An identifier is matched regardless of case, the way the registries write it, and the deprecated
 * {@code X+} as {@code X}. {@code X WITH <exception>} is judged by {@code X} when the exception is on the SPDX
 * exception list, because an exception only grants more than its license does.
 */
@UtilityClass
public final class SpdxLicenses {

    private static final String LICENSES = "/licenses/licenses.json";
    private static final String EXCEPTIONS = "/eu/ciechanowiec/airness/spdx-exceptions.txt";
    private static final String IDENTIFIER = "licenseId";
    private static final String DEPRECATED = "isDeprecatedLicenseId";
    private static final String PROPRIETARY = "UNLICENSED";
    private static final String UNKNOWN = "not an SPDX license: ";
    private static final Map<String, String> IDENTIFIERS = identifiers(list());
    private static final LicenseCatalogue CURRENT = recommended(list());
    private static final Map<String, String> EXCEPTION_IDS = exceptions();
    // htmx.org 4.0.0 declares BSD-0-Clause but ships the SPDX 0BSD text, verified on 2026-10-29.
    // https://github.com/bigskysoftware/htmx/blob/v4.0.0/LICENSE and https://spdx.org/licenses/0BSD.html
    private static final Map<String, String> REVIEWED_SPELLINGS = Map.of("bsd-0-clause", "0BSD");

    /**
     * The alternatives an npm declaration offers, each license written as its SPDX identifier.
     *
     * @param declared the declared license expression
     * @return the alternatives the allowlist judges
     */
    public static List<String> alternatives(String declared) {
        return LicenseExpression.alternatives(declared, SpdxLicenses::spelling, SpdxLicenses::exception);
    }

    /**
     * The SPDX spelling of one license identifier, or a name no allowlist entry admits when it is none.
     *
     * @param identifier a license identifier as declared
     * @return the canonical SPDX identifier
     */
    static String spelling(String identifier) {
        String bare = identifier.endsWith("+") ? identifier.substring(0, identifier.length() - 1) : identifier;
        return Optional.ofNullable(IDENTIFIERS.get(identifier.toLowerCase(Locale.ROOT)))
            .or(() -> Optional.ofNullable(IDENTIFIERS.get(bare.toLowerCase(Locale.ROOT))))
            .or(() -> Optional.ofNullable(REVIEWED_SPELLINGS.get(bare.toLowerCase(Locale.ROOT))))
            .orElse(UNKNOWN + identifier);
    }

    /**
     * Whether an exception is on the SPDX exception list.
     *
     * @param exception the exception identifier as declared
     * @return whether it is a known exception
     */
    static boolean exception(String exception) {
        return EXCEPTION_IDS.containsKey(exception.toLowerCase(Locale.ROOT));
    }

    /**
     * The identifiers a project may name its own license by: every one the list does not mark deprecated, with the
     * version of the list.
     *
     * @return the current SPDX license list
     */
    public static LicenseCatalogue current() {
        return CURRENT;
    }

    /**
     * Whether a declaration states licenses by identifiers of the list alone, or that there is none to have, which npm
     * writes as {@code UNLICENSED}. Any other text, such as {@code SEE LICENSE IN LICENSE.md}, leaves the license open.
     *
     * @param declared the declared license expression
     * @return whether nothing has to be looked up to know the license
     */
    public static boolean conclusive(String declared) {
        return PROPRIETARY.equals(declared.strip()) || expression(declared);
    }

    /**
     * Whether a declaration is an SPDX expression whose every license is on the list.
     *
     * @param declared the declared license expression
     * @return whether it is one
     */
    public static boolean expression(String declared) {
        List<String> alternatives = alternatives(declared);
        return !alternatives.isEmpty() && alternatives.stream()
            .flatMap(alternative -> Stream.of(alternative.split(LicenseExpression.CONJUNCTION, -1)))
            .allMatch(IDENTIFIERS::containsValue);
    }

    /**
     * The name of every license on the list that is not deprecated, by its identifier.
     *
     * @return the names
     */
    static Map<String, String> names() {
        return licenses(list()).filter(license -> !license.path(DEPRECATED).asBoolean()).collect(
            Collectors.toUnmodifiableMap(
                license -> license.path(IDENTIFIER).asText(), license -> license.path("name").asText()
            )
        );
    }

    /**
     * The canonical text of a license on the list, as the list publishes it.
     *
     * @param identifier the SPDX identifier, spelt as the list spells it
     * @return the text, or an empty result for an identifier the list publishes no text for
     */
    public static Optional<String> text(String identifier) {
        return Optional.of(identifier).filter(IDENTIFIERS::containsValue).flatMap(SpdxLicenses::published);
    }

    // Only an identifier of the list reaches here, so the resource name is one the list itself spells.
    private static Optional<String> published(String identifier) {
        try (InputStream stream = SpdxLicenses.class.getResourceAsStream("/licenses/" + identifier + ".txt")) {
            return Optional.ofNullable(stream).map(SpdxLicenses::read);
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not read the SPDX text of " + identifier, exception);
        }
    }

    @SneakyThrows
    private static String read(InputStream stream) {
        return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
    }

    private static Stream<JsonNode> licenses(JsonNode list) {
        return list.path("licenses").valueStream();
    }

    private static JsonNode list() {
        try (InputStream stream = SpdxLicenses.class.getResourceAsStream(LICENSES)) {
            return new ObjectMapper().readTree(
                Optional.ofNullable(stream).orElseThrow(() -> new IllegalStateException("No SPDX license list"))
            );
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not read the SPDX license list", exception);
        }
    }

    private static LicenseCatalogue recommended(JsonNode list) {
        return new LicenseCatalogue(
            list.path("licenseListVersion").asText(),
            licenses(list)
                .filter(license -> !license.path(DEPRECATED).asBoolean())
                .map(license -> license.path(IDENTIFIER).asText())
                .collect(Collectors.toUnmodifiableSet())
        );
    }

    private static Map<String, String> identifiers(JsonNode list) {
        return licenses(list).map(license -> license.path(IDENTIFIER).asText())
            .collect(Collectors.toUnmodifiableMap(id -> id.toLowerCase(Locale.ROOT), Function.identity()));
    }

    private static Map<String, String> exceptions() {
        URL resource = Optional.ofNullable(SpdxLicenses.class.getResource(EXCEPTIONS))
            .orElseThrow(() -> new IllegalStateException("No SPDX exception list"));
        try (InputStream stream = resource.openStream()) {
            String text = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            return text.lines().map(String::strip).filter(line -> !line.isEmpty() && !line.startsWith("#"))
                .collect(Collectors.toUnmodifiableMap(id -> id.toLowerCase(Locale.ROOT), Function.identity()));
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not read the SPDX exception list", exception);
        }
    }
}
