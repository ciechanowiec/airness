package eu.ciechanowiec.airness.maven.opentofu;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;
import lombok.experimental.UtilityClass;

/**
 * Reads the JSON syntax of OpenTofu into the blocks the native syntax gives. A label is a property around the block
 * there, and only the type of a block at the top of a file says how many it has.
 */
@UtilityClass
final class JsonSyntax {

    private static final int TYPED = 2;
    private static final Map<String, Integer> LABELS = Map.of(
        "resource", TYPED, "data", TYPED, "ephemeral", TYPED, "variable", 1, "output", 1, "check", 1, "module", 1,
        "run", 1, "provider", 1, "mock_provider", 1
    );

    static Block read(String text) {
        try {
            JsonNode file = new ObjectMapper().readTree(text);
            List<Block> blocks = file.properties().stream().flatMap(
                property -> labelled(
                    property.getKey(), List.of(), property.getValue(), LABELS.getOrDefault(property.getKey(), 0)
                )
            ).toList();
            return new Block("", List.of(), 0, arguments(file), blocks);
        } catch (JsonProcessingException _) {
            // OpenTofu refuses the file when it initializes the module, and says where the syntax breaks.
            return new Block("", List.of(), 0, Map.of(), List.of());
        }
    }

    private static Stream<Block> labelled(String type, List<String> labels, JsonNode value, int missing) {
        if (value.isArray()) {
            return elements(value).flatMap(element -> labelled(type, labels, element, missing));
        }
        return value.isObject() ? named(type, labels, value, missing) : Stream.empty();
    }

    private static Stream<Block> named(String type, List<String> labels, JsonNode value, int missing) {
        if (missing == 0) {
            return Stream.of(block(type, labels, value));
        }
        return value.properties().stream().flatMap(
            property -> labelled(
                type, Stream.concat(labels.stream(), Stream.of(property.getKey())).toList(), property.getValue(),
                missing - 1
            )
        );
    }

    private static Block block(String type, List<String> labels, JsonNode value) {
        List<Block> blocks = value.properties().stream()
            .flatMap(property -> labelled(property.getKey(), List.of(), property.getValue(), 0)).toList();
        return new Block(type, labels, 0, arguments(value), blocks);
    }

    private static Map<String, String> arguments(JsonNode value) {
        Map<String, String> arguments = new HashMap<>();
        value.properties().stream().filter(property -> !blocks(property.getValue()))
            .forEach(property -> arguments.put(property.getKey(), expression(property.getValue())));
        return arguments;
    }

    private static boolean blocks(JsonNode value) {
        Stream<JsonNode> candidates = value.isArray() ? elements(value) : Stream.of(value);
        return candidates.anyMatch(JsonNode::isObject);
    }

    private static String expression(JsonNode value) {
        return value.isArray()
            ? elements(value).map(JsonSyntax::expression).collect(Collectors.joining(",", "[", "]")) : value.asText();
    }

    private static Stream<JsonNode> elements(JsonNode array) {
        return StreamSupport.stream(array.spliterator(), false);
    }
}
