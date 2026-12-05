package eu.ciechanowiec.airness.governance.self;

import eu.ciechanowiec.airness.governance.Findings;
import java.util.Collection;
import java.util.List;
import lombok.experimental.UtilityClass;

/**
 * Reads the verdicts of a check run over this repository the way a self test asserts on them.
 *
 * <p>A self test expects every rule to be clean, so it compares the reports of the broken rules with an empty list:
 * a failure then prints each offence the repository holds rather than only that some rule fired.
 */
@UtilityClass
final class SelfFindings {

    /**
     * The reports of the rules that found something.
     *
     * @param findings the check's verdicts
     * @return the report of each broken rule
     */
    static List<String> broken(Collection<Findings> findings) {
        return findings.stream().filter(verdict -> !verdict.clean()).map(Findings::report).toList();
    }
}
