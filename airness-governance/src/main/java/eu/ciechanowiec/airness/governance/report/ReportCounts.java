package eu.ciechanowiec.airness.governance.report;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.experimental.UtilityClass;

/**
 * The counted phrases of the report's prose, so a number and the words beside it always agree.
 */
@UtilityClass
public final class ReportCounts {

    private static final int PERCENT = 100;

    static String plural(long count, String singular, String several) {
        return count + " " + (count == 1 ? singular : several);
    }

    static String plural(long count, String singular) {
        return plural(count, singular, singular + "s");
    }

    // The verb that agrees with a counted subject: "1 artifact version has", "2 artifact versions have".
    static String agreeing(long count, String one, String several) {
        return count == 1 ? one : several;
    }

    /**
     * Counts vulnerabilities by their severity, such as {@code 2 vulnerabilities (1 high, 1 low), in 5 package
     * versions,}, most severe first, which is the order advisories are listed in. One vulnerability often reaches
     * several packages, so it is counted once, at the severity it is listed under, and the packages it reaches are
     * counted beside it when their number differs.
     *
     * @param advisories the advisories, most severe first
     * @return the phrase, which the sentence goes on after
     */
    public static String vulnerabilities(List<ReportAdvisory> advisories) {
        Map<String, ReportSeverity> levels = new LinkedHashMap<>();
        advisories.forEach(advisory -> levels.putIfAbsent(advisory.identity(), advisory.level()));
        Map<ReportSeverity, Long> counts = levels.values().stream().collect(
            Collectors.groupingBy(
                severity -> severity, () -> new EnumMap<>(ReportSeverity.class), Collectors.counting()
            )
        );
        String breakdown = counts.entrySet().stream()
            .map(entry -> entry.getValue() + " " + entry.getKey().label().toLowerCase(Locale.ROOT))
            .collect(Collectors.joining(", "));
        long packages = advisories.stream().map(ReportAdvisory::artifact).distinct().count();
        String reach = packages == levels.size() ? "" : ", in " + plural(packages, "package version") + ",";
        return plural(levels.size(), "vulnerability", "vulnerabilities") + " (" + breakdown + ")" + reach;
    }

    static String percentOf(long count, long total) {
        return total == 0 ? "0" : String.format(Locale.ROOT, "%.1f", (double) count * PERCENT / total);
    }
}
