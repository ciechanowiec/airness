package eu.ciechanowiec.airness.governance.action;

import eu.ciechanowiec.airness.governance.Located;
import eu.ciechanowiec.airness.governance.Quotes;
import eu.ciechanowiec.airness.governance.YamlText;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;

/**
 * Reads the container images an Azure Pipelines definition runs its jobs and services in: the {@code image} of a
 * container resource or a job's container, and a job's {@code container} written as the image itself.
 *
 * <p>A job names a container resource by its alias under the same key an image stands under, and a pool names its
 * machine image under {@code image} as well, so a value is read only where it carries a tag or a digest, which
 * neither of those can. A value an expression or a variable decides is passed over.
 */
@UtilityClass
public final class AzureImages {

    private static final Pattern IMAGE = Pattern.compile(
        "(?:^[ \\t]*(?:-[ \\t]*)?|[{,][ \\t]*)(?:image|container):[ \\t]*(?<value>\"[^\"]*\"|'[^']*'|[^\\s,}#]+)"
    );
    private static final Pattern VERSIONED = Pattern.compile(
        "[A-Za-z0-9][\\w./-]*(?::[0-9]+/[\\w./-]+)?(?::\\w[\\w.-]*|(?::\\w[\\w.-]*)?@sha256:[0-9a-f]{64})"
    );

    /**
     * The images a definition names.
     *
     * @param yaml the pipeline or the template
     * @return the references with their lines, in file order
     */
    public static List<Located<String>> in(String yaml) {
        List<String> lines = yaml.lines().toList();
        return IntStream.range(0, lines.size()).boxed()
            .flatMap(index -> values(lines.get(index)).map(value -> new Located<>(index + 1, value)))
            .toList();
    }

    private static Stream<String> values(String line) {
        return IMAGE.matcher(YamlText.beforeComment(line)).results()
            .map(match -> Quotes.stripped(match.group("value")))
            .filter(value -> VERSIONED.matcher(value).matches());
    }
}
