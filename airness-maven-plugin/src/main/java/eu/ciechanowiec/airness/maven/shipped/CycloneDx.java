package eu.ciechanowiec.airness.maven.shipped;

import java.nio.charset.StandardCharsets;
import java.util.List;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;
import org.cyclonedx.Version;
import org.cyclonedx.exception.ParseException;
import org.cyclonedx.parsers.JsonParser;

/**
 * What every CycloneDX document the harness writes shares: how a component is referenced, and that the document is
 * valid.
 */
@UtilityClass
public final class CycloneDx {

    /**
     * The key a CycloneDX component is referenced by.
     */
    public static final String REFERENCE = "bom-ref";

    /**
     * Refuses a document that is no valid CycloneDX 1.6 JSON.
     *
     * @param json     the document
     * @param document what the document is, for the refusal
     * @throws IllegalStateException naming every schema error the document has
     */
    @SneakyThrows
    public static void validate(String json, String document) {
        List<ParseException> errors = new JsonParser().validate(
            json.getBytes(StandardCharsets.UTF_8), Version.VERSION_16
        );
        if (!errors.isEmpty()) {
            throw new IllegalStateException("Invalid " + document + ": " + errors);
        }
    }
}
