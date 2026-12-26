package eu.ciechanowiec.airness.maven.cloud;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import eu.ciechanowiec.airness.governance.Repository;
import eu.ciechanowiec.airness.governance.scanner.OpentofuFiles;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * The text of the modules of one initialized root module, read for the one thing OpenTofu doesn't print: whether an
 * argument is a variable and nothing more. {@code var.minor} and {@code "18.${var.minor}"} are printed alike.
 *
 * @param texts the configuration files of each module, by its key in the manifest OpenTofu keeps of them, such as
 *              {@code app.database}, and the empty text for the root module
 */
public record ModuleSources(Map<String, List<String>> texts) {

    private static final String ROOT = "";
    private static final String NAME = "@name@";
    private static final String VARIABLE = "var\\." + NAME;
    private static final String TEMPLATE = "\"\\$\\{\\s*" + VARIABLE + "\\s*}\"";
    private static final String WHOLE = "(?:" + VARIABLE + '|' + TEMPLATE + ")\\s*(?:#.*|//.*|/\\*.*\\*/\\s*)?";
    private static final String READ = VARIABLE + "(?![\\w-])";
    // An argument on a line of its own, and a property of the JSON syntax.
    private static final String ASSIGNED = "(?m)^[ \\t]*" + NAME + "[ \\t]*=(?!=)[ \\t]*(?<value>.*)$|\"" + NAME
        + "\"\\s*:\\s*(?<json>\"(?:\\\\.|[^\"\\\\])*+\")";

    /**
     * Copies the texts, so they cannot change after they were read.
     *
     * @param texts the configuration files of each module, by its key
     */
    public ModuleSources {
        texts = Map.copyOf(texts);
    }

    /**
     * Reads the modules of a root module OpenTofu initialized.
     *
     * @param directory the directory of the root module
     * @return the sources
     * @throws IOException when a file cannot be read
     */
    public static ModuleSources of(Path directory) throws IOException {
        Map<String, List<String>> texts = new HashMap<>();
        texts.put(ROOT, texts(directory));
        // Written once a module is called, so a root module that calls none has no manifest.
        Path manifest = directory.resolve(".terraform").resolve("modules").resolve("modules.json");
        if (Files.isRegularFile(manifest)) {
            for (JsonNode module : new ObjectMapper().readTree(manifest.toFile()).path("Modules")) {
                texts.put(module.path("Key").asText(), texts(directory.resolve(module.path("Dir").asText())));
            }
        }
        return new ModuleSources(texts);
    }

    /**
     * Whether an argument of a module is one variable and nothing more, wherever the module sets that argument from
     * the variable.
     *
     * @param module   the key of the module
     * @param argument the argument, such as {@code engine_version}
     * @param variable the variable
     * @return whether the argument has the variable's value, false when the text doesn't show it
     */
    boolean whole(String module, String argument, String variable) {
        Pattern read = named(READ, variable);
        Pattern whole = named(WHOLE, variable);
        List<String> values = this.texts.getOrDefault(module, List.of()).stream()
            .flatMap(text -> named(ASSIGNED, argument).matcher(text).results())
            .map(found -> found.start("value") < 0 ? found.group("json") : found.group("value"))
            .filter(value -> read.matcher(value).find())
            .toList();
        return !values.isEmpty() && values.stream().allMatch(value -> whole.matcher(value).matches());
    }

    private static Pattern named(String pattern, String name) {
        return Pattern.compile(pattern.replace(NAME, Pattern.quote(name)));
    }

    private static List<String> texts(Path directory) throws IOException {
        if (!Files.isDirectory(directory)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(directory)) {
            return files.filter(Files::isRegularFile).filter(OpentofuFiles::configuration).sorted()
                .map(file -> Repository.readText(file).orElse("")).toList();
        }
    }
}
