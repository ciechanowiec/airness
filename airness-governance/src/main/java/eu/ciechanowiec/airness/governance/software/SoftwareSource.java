package eu.ciechanowiec.airness.governance.software;

import java.util.List;
import java.util.Map;

/**
 * The source code a report describes.
 *
 * @param commit     the Git commit
 * @param changed    whether the source code held changes that aren't part of the commit
 * @param files      how many files it has
 * @param lines      the lines that aren't blank, by the type of their file
 * @param configured what the files that Checkov reads configure, such as {@code build pipelines}
 */
public record SoftwareSource(
    String commit, boolean changed, int files, Map<SourceArea, Integer> lines, List<String> configured
) {

    public SoftwareSource {
        lines = Map.copyOf(lines);
        configured = List.copyOf(configured);
    }
}
