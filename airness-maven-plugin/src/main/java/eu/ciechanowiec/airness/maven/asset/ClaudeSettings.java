package eu.ciechanowiec.airness.maven.asset;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.json.JsonReadFeature;
import com.fasterxml.jackson.core.util.DefaultIndenter;
import com.fasterxml.jackson.core.util.DefaultPrettyPrinter;
import com.fasterxml.jackson.core.util.Separators;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import eu.ciechanowiec.airness.governance.Repository;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.StreamSupport;
import lombok.experimental.UtilityClass;

/**
 * Reads the deny rules and the enabled plugins of an agent runtime settings file, and removes deny rules.
 *
 * <p>The runtime accepts comments and trailing commas in its settings, so they are accepted here too. A
 * file that is absent, or that the runtime could not read either, carries no rule and enables no plugin, which is
 * what the runtime then enforces.
 */
@UtilityClass
public final class ClaudeSettings {

    /**
     * The shared settings file at the repository root.
     */
    static final String SHARED = ".claude/settings.json";

    private static final String PERMISSIONS = "permissions";
    private static final String DENY = "deny";
    private static final String PLUGINS = "enabledPlugins";
    // Two spaces a level, one rule a line, and a space after each colon only, as the file is ordinarily written.
    private static final DefaultIndenter INDENT = new DefaultIndenter("  ", "\n");
    private static final DefaultPrettyPrinter PRINTER = new DefaultPrettyPrinter()
        .withSeparators(Separators.createDefaultInstance().withObjectFieldValueSpacing(Separators.Spacing.AFTER))
        .withObjectIndenter(INDENT).withArrayIndenter(INDENT);
    private static final ObjectMapper JSON = JsonMapper.builder()
        .enable(JsonReadFeature.ALLOW_JAVA_COMMENTS, JsonReadFeature.ALLOW_TRAILING_COMMA)
        .build();

    /**
     * The deny rules of a settings file.
     *
     * @param file the settings file
     * @return the string rules, empty when the file or its deny list is absent or unreadable
     */
    static List<String> denials(Path file) {
        return read(file)
            .map(settings -> settings.path(PERMISSIONS).path(DENY))
            .filter(JsonNode::isArray)
            .map(
                rules -> StreamSupport.stream(rules.spliterator(), false)
                    .filter(JsonNode::isTextual)
                    .map(JsonNode::asText)
                    .toList()
            ).orElseGet(List::of);
    }

    /**
     * The plugins the shared settings of a repository enable. Settings Git ignores reach no other checkout, so they
     * count as absent.
     *
     * @param root the working tree root
     * @return the plugins set to true, each as {@code <name>@<marketplace>}, in the order of the file
     */
    public static List<String> enabledPlugins(Path root) {
        return Repository.trackedFiles(root).stream()
            .filter(root.resolve(SHARED)::equals)
            .flatMap(file -> read(file).stream())
            .flatMap(settings -> settings.path(PLUGINS).properties().stream())
            .filter(plugin -> plugin.getValue().booleanValue())
            .map(Map.Entry::getKey)
            .toList();
    }

    /**
     * Removes the given deny rules, keeping every other rule and key the file holds. What the removal leaves empty
     * goes with it: the deny list, the permissions, and the file itself.
     *
     * @param file  the settings file, left untouched when it holds none of the rules
     * @param rules the rules the deny list must not hold
     */
    static void removeDenials(Path file, Collection<String> rules) {
        if (denials(file).stream().noneMatch(rules::contains)) {
            return;
        }
        read(file).map(ObjectNode.class::cast).ifPresent(
            settings -> {
                ObjectNode permissions = (ObjectNode) settings.path(PERMISSIONS);
                ArrayNode denied = (ArrayNode) permissions.path(DENY);
                denied.removeIf(rule -> rule.isTextual() && rules.contains(rule.asText()));
                prune(permissions, DENY);
                prune(settings, PERMISSIONS);
                write(file, settings);
            }
        );
    }

    private static void prune(ObjectNode parent, String key) {
        if (parent.path(key).isEmpty()) {
            parent.remove(key);
        }
    }

    private static void write(Path file, ObjectNode settings) {
        try {
            if (settings.isEmpty()) {
                Files.delete(file);
            } else {
                Files.writeString(file, JSON.writer(PRINTER).writeValueAsString(settings) + '\n');
            }
        } catch (JsonProcessingException exception) {
            throw new UncheckedIOException("Could not serialize the settings for " + file, exception);
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not write " + file, exception);
        }
    }

    private static Optional<JsonNode> read(Path file) {
        try {
            return Files.isRegularFile(file) ? Optional.ofNullable(JSON.readTree(file.toFile())) : Optional.empty();
        } catch (IOException _) {
            return Optional.empty();
        }
    }
}
