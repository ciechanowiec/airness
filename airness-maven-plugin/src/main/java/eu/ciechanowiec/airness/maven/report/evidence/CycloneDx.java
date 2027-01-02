package eu.ciechanowiec.airness.maven.report.evidence;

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
     * The property that names an image a component is in, by the path of its Dockerfile within the repository.
     */
    public static final String IMAGE = "airness:image";

    /**
     * The property that says whether the host that built the inventory installed an npm package.
     */
    public static final String INSTALLED = "airness:installed";

    /**
     * The key a CycloneDX component is referenced by.
     */
    public static final String REFERENCE = "bom-ref";

    /**
     * The document's list of components.
     */
    public static final String COMPONENTS = "components";

    /**
     * The document's list of what each component depends on.
     */
    public static final String DEPENDENCIES = "dependencies";

    /**
     * The references an entry of the dependencies depends on.
     */
    public static final String DEPENDS_ON = "dependsOn";

    /**
     * The field of a license that says whether the supplier declared it or an examination concluded it.
     */
    public static final String ACKNOWLEDGEMENT = "acknowledgement";

    /**
     * The acknowledgement of a license an examination concluded.
     */
    public static final String CONCLUDED = "concluded";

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
