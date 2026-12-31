package eu.ciechanowiec.airness.governance.software;

import eu.ciechanowiec.airness.governance.report.LicenseClass;
import eu.ciechanowiec.airness.governance.report.LicenseExpression;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The figure of the licenses of the included components, and what a reader has to know to read it.
 *
 * @param bars   the bars, the most frequent license first
 * @param weak   whether a bar marks a weak copyleft license
 * @param choice whether a component offers a choice of licenses
 * @param mild   whether a component offers a permissive license beside a copyleft one
 * @param joint  whether several licenses of a component apply together
 * @param rest   how many components the bar of the less frequent licenses combines
 * @param hidden how many of those have a weak copyleft license
 */
public record LicenseChart(
    List<Bar> bars, boolean weak, boolean choice, boolean mild, boolean joint, int rest, int hidden
) {

    private static final int SHOWN = 8;
    private static final int LONGEST_LABEL = 42;

    public LicenseChart {
        bars = List.copyOf(bars);
    }

    static LicenseChart of(List<SoftwareComponent> included) {
        Map<String, Long> tally = included.stream().collect(
            Collectors.groupingBy(SoftwareComponent::license, LinkedHashMap::new, Collectors.counting())
        );
        List<String> shown = tally.entrySet().stream()
            .sorted(Map.Entry.comparingByValue(Comparator.reverseOrder())).limit(SHOWN)
            .map(Map.Entry::getKey).toList();
        Set<String> weak = included.stream().filter(entry -> entry.level() == LicenseClass.WEAK_COPYLEFT)
            .map(SoftwareComponent::license).collect(Collectors.toUnmodifiableSet());
        List<SoftwareComponent> others = included.stream().filter(entry -> !shown.contains(entry.license())).toList();
        Stream<Bar> bars = shown.stream().map(
            license -> new Bar(
                label(license), Math.toIntExact(tally.getOrDefault(license, 0L)),
                weak.contains(license) ? Bar.AMBER : Bar.BLUE
            )
        );
        Stream<Bar> combined = others.isEmpty() ? Stream.empty()
            : Stream.of(new Bar("Other licenses", others.size(), Bar.GRAY));
        return new LicenseChart(
            Stream.concat(bars, combined).toList(), shown.stream().anyMatch(weak::contains),
            included.stream().anyMatch(entry -> entry.license().contains(LicenseExpression.DISJUNCTION)),
            included.stream().anyMatch(LicenseChart::mild),
            included.stream().anyMatch(entry -> entry.license().contains(LicenseExpression.CONJUNCTION)), others.size(),
            Math.toIntExact(others.stream().filter(entry -> weak.contains(entry.license())).count())
        );
    }

    private static boolean mild(SoftwareComponent component) {
        return component.license().contains(LicenseExpression.DISJUNCTION) && component.level()
            == LicenseClass.PERMISSIVE
            && Copyleft.named(component.license());
    }

    private static String label(String license) {
        String line = new AsciiDocText().plain(license);
        String words = line.isEmpty() ? "Not stated"
            : line.replace(LicenseExpression.DISJUNCTION, " or ").replace(LicenseExpression.CONJUNCTION, " and ");
        if (words.length() <= LONGEST_LABEL) {
            return words;
        }
        String cut = words.substring(0, LONGEST_LABEL - 2);
        int end = cut.lastIndexOf(' ');
        return (end < 0 ? cut : cut.substring(0, end)) + " ...";
    }
}
