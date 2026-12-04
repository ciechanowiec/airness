package eu.ciechanowiec.airness.maven.report.evidence;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Optional;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;

/**
 * Strict JSON evidence reading and stable content hashes.
 */
@UtilityClass
public final class ReportJson {

    private static final int ABBREVIATION = 200;

    /**
     * Reads a compliance evidence document, which must be a regular file that holds a JSON object.
     *
     * @param file the evidence file
     * @return the document
     * @throws IllegalStateException when the file is missing, a symbolic link, empty or not an object
     */
    @SneakyThrows
    public static JsonNode read(Path file) {
        if (!Files.isRegularFile(file) || Files.isSymbolicLink(file)) {
            throw new IllegalStateException("Missing or unsafe compliance evidence: " + file);
        }
        JsonNode document = Optional.ofNullable(new ObjectMapper().readTree(file.toFile()))
            .orElseThrow(() -> new IllegalStateException("Empty compliance evidence: " + file));
        if (!document.isObject()) {
            throw new IllegalStateException("Malformed compliance evidence: " + file);
        }
        return document;
    }

    /**
     * Reads a JSON document a tool printed.
     *
     * @param text what the tool printed
     * @return the document, an object or an array
     * @throws IllegalStateException when the text is empty or is no JSON document
     */
    public static JsonNode parse(String text) {
        try {
            return Optional.ofNullable(new ObjectMapper().readTree(text)).filter(JsonNode::isContainerNode).orElseThrow(
                () -> new IllegalStateException("A tool printed no JSON document: " + abbreviated(text))
            );
        } catch (JsonMappingException exception) {
            throw new IllegalStateException("A tool printed JSON no tree holds: " + abbreviated(text), exception);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("A tool printed malformed JSON: " + abbreviated(text), exception);
        }
    }

    /**
     * Writes a value as JSON with sorted keys, escaping angle brackets and ampersands so the text can be
     * embedded in HTML.
     *
     * @param value the value
     * @return the JSON text
     */
    @SneakyThrows
    public static String encode(Object value) {
        return new ObjectMapper().enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS).writeValueAsString(value)
            .replace("<", "\\u003c").replace(">", "\\u003e")
            .replace("&", "\\u0026");
    }

    /**
     * Writes a value as JSON to a file, creating the directories above it.
     *
     * @param file  the file
     * @param value the value
     */
    @SneakyThrows
    public static void write(Path file, Object value) {
        Files.createDirectories(file.getParent());
        Files.writeString(file, encode(value));
    }

    /**
     * The SHA-256 digest of a text's UTF-8 bytes, in hexadecimal.
     *
     * @param text the text
     * @return the digest
     */
    @SneakyThrows
    public static String hash(String text) {
        return HexFormat.of().formatHex(
            MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8))
        );
    }

    private static String abbreviated(String text) {
        String stripped = text.strip();
        return stripped.length() <= ABBREVIATION ? stripped : stripped.substring(0, ABBREVIATION) + "...";
    }

    /**
     * A text field a piece of evidence must carry.
     *
     * @param object the evidence
     * @param name   the field
     * @return the field's text
     * @throws IllegalStateException when the field is missing, not text or blank
     */
    public static String required(JsonNode object, String name) {
        JsonNode value = object.path(name);
        if (!value.isTextual() || value.asText().isBlank()) {
            throw new IllegalStateException("Compliance evidence has no " + name);
        }
        return value.asText();
    }
}
