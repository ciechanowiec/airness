package eu.ciechanowiec.airness.governance.artifact;

import eu.ciechanowiec.airness.governance.Findings;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Every shade configuration of a module still leaves out the files {@link ForeignFiles} names.
 *
 * <p>Maven merges a project's list into an inherited list of the same name element by element, so a project that
 * declares a filter of its own replaces the inherited filter's first patterns with its own and keeps the rest, or
 * replaces the filter whole. Either way, files the harness keeps out of every product reach the archive, and the
 * archive check finds them only after the package phase. This finds the cause before any work is done, and names the
 * attribute that adds a project's filters to the inherited one instead.
 */
public final class ShadeFilterCheck {

    private static final String HEADLINE = "Shade configurations that drop the inherited filters of dependency legal"
        + " and documentation files";

    private final Map<String, List<String>> excludes;

    /**
     * Creates the check over the effective filter excludes of a module's shade configurations.
     *
     * @param excludes the excludes of the filters that apply to every artifact, per configuration
     */
    public ShadeFilterCheck(Map<String, List<String>> excludes) {
        this.excludes = Map.copyOf(excludes);
    }

    /**
     * The one rule, with one offence per configuration that lacks an inherited pattern.
     *
     * @return the verdict
     */
    public List<Findings> findings() {
        return List.of(
            new Findings(
                HEADLINE, this.excludes.entrySet().stream().sorted(Map.Entry.comparingByKey())
                    .flatMap(entry -> offence(entry.getKey(), entry.getValue()).stream()).toList()
            )
        );
    }

    private static List<String> offence(String configuration, List<String> declared) {
        Set<String> present = new HashSet<>(declared);
        List<String> missing = ForeignFiles.excludes().stream().filter(pattern -> !present.contains(pattern)).toList();
        return missing.isEmpty() ? List.of() : List.of(
            "%s: its filters leave in %s and %d more of the inherited excludes; declare"
                .formatted(configuration, missing.getFirst(), missing.size() - 1)
                + " <filters combine.children=\"append\"> so the project's filters add to the inherited one"
        );
    }
}
