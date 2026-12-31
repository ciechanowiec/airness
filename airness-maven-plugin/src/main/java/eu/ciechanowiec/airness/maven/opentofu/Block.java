package eu.ciechanowiec.airness.maven.opentofu;

import eu.ciechanowiec.airness.governance.Repository;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * One block of an OpenTofu file, or the whole file, whichever of the two syntaxes it is written in.
 *
 * @param type      the type, such as {@code variable}, or an empty text for the whole file
 * @param labels    the labels, such as the name of the variable
 * @param line      the line the block starts on, or 0 where the JSON syntax gives none
 * @param arguments the expression of each argument, by its name
 * @param blocks    the blocks inside it, in the order written
 */
record Block(String type, List<String> labels, int line, Map<String, String> arguments, List<Block> blocks) {

    /**
     * The type of the block that calls a module, or names the one a run tests.
     */
    static final String MODULE = "module";

    private static final Pattern REFERENCE = Pattern.compile(
        "[\\p{L}_][\\p{L}\\p{N}_-]*+(?:\\.[\\p{L}\\p{N}_-]++|\\[(?:\"[^\"]*+\"|[^\\]\"]*+)])*+"
    );
    private static final Pattern INDEX = Pattern.compile("\\[(?:\"[^\"]*+\"|[^\\]\"]*+)]");
    // What a reference names without the part of it: terraform_data.size out of resource.terraform_data.size.0.input.
    private static final Pattern OBJECT = Pattern.compile(
        "^(?:resource\\.)?((?:(?:data|ephemeral)\\.)?[^.]+\\.[^.]+).*"
    );
    private static final String QUOTE = "\"";

    Block {
        labels = List.copyOf(labels);
        arguments = Map.copyOf(arguments);
        blocks = List.copyOf(blocks);
    }

    /**
     * Reads a file.
     *
     * @param file the file, in the JSON syntax when its name ends in {@code .json}
     * @return the whole file as one block
     */
    static Block read(Path file) {
        String text = Repository.readText(file).orElse("");
        return String.valueOf(file.getFileName()).endsWith(".json") ? JsonSyntax.read(text) : NativeSyntax.read(text);
    }

    Stream<Block> all(String wanted) {
        return this.blocks.stream().filter(block -> wanted.equals(block.type));
    }

    boolean holds(String wanted) {
        return this.all(wanted).findAny().isPresent();
    }

    /**
     * The keyword or the text an argument is, without quotation marks.
     *
     * @param argument the name of the argument
     * @return its value, or an empty text when the block does not set it
     */
    String literal(String argument) {
        return this.arguments.getOrDefault(argument, "").replace(QUOTE, "");
    }

    /**
     * The objects a list names, such as {@code var.size} and {@code terraform_data.size}, each without the index of
     * an instance, the name of an attribute and the {@code resource} OpenTofu allows in front.
     *
     * @param argument the name of the argument that holds the list
     * @return the addresses, in the order written
     */
    List<String> references(String argument) {
        return REFERENCE.matcher(this.arguments.getOrDefault(argument, "")).results()
            .map(reference -> INDEX.matcher(reference.group()).replaceAll(""))
            .map(reference -> OBJECT.matcher(reference).replaceFirst("$1")).toList();
    }

    /**
     * Every expression in the block and in the blocks inside it.
     *
     * @return the expressions
     */
    Stream<String> expressions() {
        return Stream.concat(
            this.arguments.values().stream(), this.blocks.stream().flatMap(Block::expressions)
        );
    }

    /**
     * What the block sets, whether as an argument or, as the JSON syntax writes an object, as a block.
     *
     * @return the names
     */
    Stream<String> names() {
        return Stream.concat(this.arguments.keySet().stream(), this.blocks.stream().map(Block::type));
    }
}
