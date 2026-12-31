package eu.ciechanowiec.airness.maven.azure;

import java.util.regex.Pattern;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.nodes.ScalarNode;

/**
 * A shell script a step of a workflow or a pipeline carries in the definition itself.
 *
 * @param line  the line of the definition its first line stands on
 * @param block whether each of its lines is a line of the definition, as in a literal block
 * @param text  the script as the definition writes it
 */
public record InlineScript(int line, boolean block, String text) {

    // An expression, which GitHub Actions and Azure DevOps replace before a shell reads the script, and a macro that
    // names one variable, which Azure DevOps replaces.
    private static final Pattern REPLACED = Pattern.compile("\\$\\{\\{.*?}}|\\$\\([A-Za-z_][\\w.-]*\\)");

    /**
     * The script a value of a definition holds. The first line of a literal block stands below the line its key is on.
     *
     * @param scalar the value
     * @return the script
     */
    public static InlineScript of(ScalarNode scalar) {
        boolean block = scalar.getScalarStyle() == DumperOptions.ScalarStyle.LITERAL;
        return new InlineScript(PipelineNodes.line(scalar) + (block ? 1 : 0), block, scalar.getValue());
    }

    /**
     * The script as a shell analyzer can read it: what is replaced before the shell starts is written as
     * underscores of the same length, so an analyzer neither reads a macro as a command nor loses its place.
     *
     * @return the script
     */
    public String masked() {
        return REPLACED.matcher(this.text).replaceAll(replaced -> "_".repeat(replaced.group().length()));
    }

    /**
     * The line of the definition a line of the script stands on.
     *
     * @param number the one-based line of the script
     * @return the line of the definition, which is the script's first for a script written in another form
     */
    public int at(int number) {
        return this.block ? this.line + number - 1 : this.line;
    }
}
