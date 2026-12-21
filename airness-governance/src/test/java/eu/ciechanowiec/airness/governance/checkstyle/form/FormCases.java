package eu.ciechanowiec.airness.governance.checkstyle.form;

import eu.ciechanowiec.airness.governance.checkstyle.CheckstyleRule;
import java.nio.file.Path;
import java.util.List;
import lombok.experimental.UtilityClass;

/**
 * Runs one rule over a list of sources and returns those it judged otherwise than expected, so that a failing test
 * names every case it got wrong rather than only the first.
 */
@UtilityClass
final class FormCases {

    static List<String> unreported(Path directory, String rule, List<String> sources) {
        return sources.stream().filter(source -> CheckstyleRule.findings(directory, source, rule) != 1).toList();
    }

    static List<String> reported(Path directory, String rule, List<String> sources) {
        return sources.stream().filter(source -> CheckstyleRule.findings(directory, source, rule) != 0).toList();
    }
}
