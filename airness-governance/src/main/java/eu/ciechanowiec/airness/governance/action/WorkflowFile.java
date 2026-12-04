package eu.ciechanowiec.airness.governance.action;

import eu.ciechanowiec.airness.governance.Located;
import eu.ciechanowiec.airness.governance.Quotes;
import eu.ciechanowiec.airness.governance.YamlText;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;

/**
 * Reads what a GitHub Actions workflow names that a rule judges: the images of its service containers, job
 * containers, and Docker actions, the JDK distribution a setup step installs, and every action a step uses.
 *
 * <p>A line reader, since each is one key and the value beside it. A job container written as a
 * mapping names its image on an {@code image} line of its own, which the same pattern reads. A value
 * carrying a workflow expression stays as written, and the rule reports it as one it cannot judge.
 */
@UtilityClass
public final class WorkflowFile {

    private static final Pattern IMAGE = Pattern.compile("^[ \\t]*(?:-[ \\t]*)?image:[ \\t]*(?<value>[^\\s#].*)$");
    private static final Pattern CONTAINER = Pattern.compile("^[ \\t]*container:[ \\t]*(?<value>[^\\s#].*)$");
    private static final Pattern DOCKER_ACTION = Pattern.compile("uses:[ \\t]*['\"]?docker://(?<value>[^'\"]+)");
    private static final Pattern USES = Pattern.compile("^[ \\t]*(?:-[ \\t]*)?uses:[ \\t]*(?<value>[^\\s#].*)$");
    // A step written as a flow mapping, as in "- { uses: owner/repo@ref, with: ... }", ends its value at a comma.
    private static final Pattern FLOW_USES = Pattern.compile(
        "[{,][ \\t]*uses:[ \\t]*(?<value>\"[^\"]*\"|'[^']*'|[^\\s,}#]+)"
    );
    private static final Pattern DISTRIBUTION = Pattern.compile("^[ \\t]*distribution:[ \\t]*(?<value>[^\\s#].*)$");
    private static final String COMMENT = "#";

    /**
     * The images a workflow pulls.
     *
     * @param yaml the workflow
     * @return the references with their lines, in file order
     */
    public static List<Located<String>> images(String yaml) {
        return values(yaml, DOCKER_ACTION, IMAGE, CONTAINER);
    }

    /**
     * The JDK distributions a workflow installs.
     *
     * @param yaml the workflow
     * @return the distribution names with their lines, in file order
     */
    public static List<Located<String>> distributions(String yaml) {
        return values(yaml, DISTRIBUTION);
    }

    /**
     * Every action, local action, Docker action and reusable workflow the steps or jobs of a workflow or a
     * composite action use, as written.
     *
     * @param yaml the workflow or the action metadata
     * @return the values of the {@code uses} keys with their lines, in file order, quotation marks removed
     */
    static List<Located<String>> actions(String yaml) {
        return values(yaml, USES, FLOW_USES);
    }

    private static List<Located<String>> values(String yaml, Pattern... patterns) {
        String[] lines = yaml.split("\n", -1);
        return IntStream.range(0, lines.length)
            .boxed()
            .filter(index -> !lines[index].strip().startsWith(COMMENT))
            .flatMap(index -> valueIn(lines[index], patterns).stream().map(value -> new Located<>(index + 1, value)))
            .toList();
    }

    private static Optional<String> valueIn(String line, Pattern... patterns) {
        return Stream.of(patterns)
            .map(pattern -> pattern.matcher(line))
            .filter(Matcher::find)
            .findFirst()
            .map(matched -> Quotes.stripped(YamlText.beforeComment(matched.group("value"))));
    }
}
