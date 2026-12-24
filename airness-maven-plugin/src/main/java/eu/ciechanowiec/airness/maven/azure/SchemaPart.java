package eu.ciechanowiec.airness.maven.azure;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.yaml.snakeyaml.nodes.MappingNode;
import org.yaml.snakeyaml.nodes.Node;
import org.yaml.snakeyaml.nodes.SequenceNode;

/**
 * One part of the Azure Pipelines schema, read through the keywords that schema uses, with the definition it refers
 * to in the place of a reference.
 *
 * @param definitions the definitions of the whole schema
 * @param declared    the keywords of this part
 */
record SchemaPart(JsonNode definitions, JsonNode declared) {

    private static final String REFERENCE = "$ref";
    private static final String CHOICE = "anyOf";
    private static final Pattern LITERAL = Pattern.compile("\\^([\\w-]+)\\$");

    /**
     * Puts the definition a reference names in its place.
     *
     * @param definitions the definitions of the whole schema
     * @param declared    the keywords as the schema writes them
     */
    SchemaPart {
        declared = resolved(definitions, declared);
    }

    /**
     * The kind of a node, as the schema names it, which describes every scalar as a string.
     *
     * @param node the node
     * @return the kind
     */
    static String kind(Node node) {
        return switch (node) {
            case MappingNode _ -> "object";
            case SequenceNode _ -> "array";
            default -> "string";
        };
    }

    /**
     * The kind a node has to be of.
     *
     * @param node the node, whose own kind stands where the part names none
     * @return the kind
     */
    String expected(Node node) {
        return this.declared.path("type").asText(kind(node));
    }

    /**
     * What a node may be instead, when the part offers a choice.
     *
     * @return the alternatives, none when it offers no choice
     */
    List<SchemaPart> alternatives() {
        return this.declared.path(CHOICE).valueStream().map(this::part).toList();
    }

    /**
     * What each item of a list has to be.
     *
     * @return the part that describes an item
     */
    SchemaPart item() {
        return this.part(this.declared.path("items"));
    }

    /**
     * What the value of a key has to be.
     *
     * @param key the key
     * @return the part that describes the value, or nothing for a key the part does not name
     */
    Optional<SchemaPart> property(String key) {
        return Optional.of(this.properties().path(key)).filter(found -> !found.isMissingNode()).or(
            () -> this.declared.path("patternProperties").propertyStream()
                .filter(pattern -> Pattern.compile(pattern.getKey()).matcher(key).find())
                .map(Map.Entry::getValue)
                .findFirst()
        ).map(this::part);
    }

    /**
     * Whether a mapping may hold only the keys the part names.
     *
     * @return whether any other key is refused
     */
    boolean closed() {
        return !this.declared.path("additionalProperties").asBoolean(true);
    }

    /**
     * The keys the part names.
     *
     * @return the keys, sorted and separated by commas
     */
    String keys() {
        return this.properties().propertyStream().map(Map.Entry::getKey).sorted().collect(Collectors.joining(", "));
    }

    /**
     * The keys a mapping has to hold.
     *
     * @return the keys
     */
    List<String> required() {
        return texts(this.declared.path("required")).toList();
    }

    /**
     * The values a scalar may have.
     *
     * @return the values, none when the part lists none
     */
    List<String> listed() {
        return texts(this.declared.path("enum")).toList();
    }

    /**
     * The pattern a scalar has to match.
     *
     * @return the pattern, which matches everything when the part names none
     */
    Pattern pattern() {
        return Pattern.compile(
            this.declared.path("pattern").asText(""), this.declared.has("ignoreCase") ? Pattern.CASE_INSENSITIVE : 0
        );
    }

    /**
     * Whether a node is of the kind the part, or one of its alternatives, describes.
     *
     * @param node the node
     * @return whether the kinds agree
     */
    boolean accepts(Node node) {
        List<SchemaPart> alternatives = this.alternatives();
        return alternatives.isEmpty()
            ? this.expected(node).equals(kind(node))
            : alternatives.stream().anyMatch(alternative -> alternative.accepts(node));
    }

    /**
     * The key that says a mapping is this part, such as {@code bash} for one kind of step, of every alternative.
     *
     * @return the leading keys
     */
    Stream<String> leading() {
        return Stream.concat(
            texts(this.declared.path("firstProperty")).limit(1),
            this.alternatives().stream().flatMap(SchemaPart::leading)
        );
    }

    /**
     * Whether a node holds a leading key of the part.
     *
     * @param node the node
     * @return whether it says it is this part
     */
    boolean led(Node node) {
        return node instanceof MappingNode mapping
            && this.leading().anyMatch(key -> PipelineNodes.value(mapping, key).isPresent());
    }

    /**
     * Every value written out in the part and in its alternatives, as a list or as a pattern of one value.
     *
     * @return the values
     */
    Stream<String> known() {
        return Stream.of(
            this.listed().stream(),
            LITERAL.matcher(this.declared.path("pattern").asText("")).results().map(literal -> literal.group(1)),
            this.alternatives().stream().flatMap(SchemaPart::known)
        ).flatMap(stream -> stream);
    }

    private SchemaPart part(JsonNode keywords) {
        return new SchemaPart(this.definitions, keywords);
    }

    private JsonNode properties() {
        return this.declared.path("properties");
    }

    private static Stream<String> texts(JsonNode list) {
        return list.valueStream().map(JsonNode::asText);
    }

    private static JsonNode resolved(JsonNode definitions, JsonNode keywords) {
        String reference = keywords.path(REFERENCE).asText("");
        return reference.isEmpty() ? keywords
            : resolved(definitions, definitions.path(reference.substring(reference.lastIndexOf('/') + 1)));
    }
}
