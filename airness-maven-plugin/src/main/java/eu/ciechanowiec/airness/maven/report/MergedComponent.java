package eu.ciechanowiec.airness.maven.report;

import eu.ciechanowiec.airness.Justification;
import eu.ciechanowiec.airness.maven.report.evidence.CycloneDx;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;

/**
 * One component of the aggregate inventory, made of two entries that name the same package.
 */
@UtilityClass
final class MergedComponent {

    private static final Map<String, String> INSTALLED = Map.of("name", CycloneDx.INSTALLED, "value", "true");
    private static final Map<String, String> NOT_INSTALLED = Map.of("name", CycloneDx.INSTALLED, "value", "false");

    /**
     * Joins two entries, so that neither one's facts are lost.
     *
     * @param first  the entry that wins, such as an npm document's, which carries the package's scope and its
     *               direct-dependency mark
     * @param second the other entry, such as the license inventory's, which records the uses of the modules
     * @return the joined entry, with the license either knows
     */
    @SuppressWarnings("unchecked")
    @Justification("JSON objects read as maps hold lists of maps under properties, as the CycloneDX schema has them")
    static Map<String, Object> of(Map<String, Object> first, Map<String, Object> second) {
        List<Object> properties = Stream.of(first, second).flatMap(
            component -> ((Collection<Object>) component.getOrDefault(ReportSbom.PROPERTIES, List.of())).stream()
        ).distinct().toList();
        Map<String, Object> merged = new LinkedHashMap<>(first);
        merged.put(ReportSbom.PROPERTIES, properties);
        if (properties.contains(INSTALLED)) {
            install(merged, properties);
        }
        if (List.of().equals(merged.get(ReportSbom.LICENSES)) && second.containsKey(ReportSbom.LICENSES)) {
            merged.put(ReportSbom.LICENSES, second.get(ReportSbom.LICENSES));
        }
        return merged;
    }

    // Two node projects can resolve one package of another platform, and only one of them install it.
    private static void install(Map<String, Object> merged, Collection<Object> properties) {
        merged.put(
            ReportSbom.PROPERTIES, properties.stream().filter(property -> !NOT_INSTALLED.equals(property)).toList()
        );
        merged.computeIfPresent("scope", (_, _) -> "required");
    }
}
