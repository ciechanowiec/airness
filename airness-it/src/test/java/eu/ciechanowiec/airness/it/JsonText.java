package eu.ciechanowiec.airness.it;

import com.fasterxml.jackson.core.util.DefaultIndenter;
import com.fasterxml.jackson.core.util.DefaultPrettyPrinter;
import com.fasterxml.jackson.core.util.Separators;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectWriter;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;

/**
 * The JSON a case reads and writes, printed the way npm prints a {@code package.json}: two blanks an indent, every
 * entry on a line of its own and a line break at the end.
 */
@UtilityClass
public final class JsonText {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final DefaultIndenter INDENTER = new DefaultIndenter("  ", "\n");
    private static final ObjectWriter WRITER = MAPPER.writer(
        new DefaultPrettyPrinter(
            Separators.createDefaultInstance().withObjectFieldValueSpacing(Separators.Spacing.AFTER)
                .withObjectEmptySeparator("").withArrayEmptySeparator("")
        ).withObjectIndenter(INDENTER).withArrayIndenter(INDENTER)
    );

    /**
     * Reads a document.
     *
     * @param text its text
     * @return its root
     */
    @SneakyThrows
    public static JsonNode read(String text) {
        return MAPPER.readTree(text);
    }

    /**
     * Reads a document whose root is an object, such as a {@code package.json}.
     *
     * @param text its text
     * @return the object
     */
    @SneakyThrows
    public static ObjectNode object(String text) {
        return MAPPER.readValue(text, ObjectNode.class);
    }

    /**
     * The texts an array holds.
     *
     * @param array the array
     * @return its texts, none when it is no array
     */
    public static List<String> texts(JsonNode array) {
        return array.valueStream().map(JsonNode::asText).toList();
    }

    /**
     * Prints an object.
     *
     * @param document the object
     * @return its text
     */
    @SneakyThrows
    static String printed(ObjectNode document) {
        return WRITER.writeValueAsString(document) + "\n";
    }
}
