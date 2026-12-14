package eu.ciechanowiec.airness.governance.notices;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The part of the notices that sums them up: how many components they name, and how many of them each license
 * covers.
 */
final class SummaryPart {

    private static final String ROW = "    ";
    private static final String INDENT = "  ";
    private static final String COMPONENTS = " components";

    private final List<NumberedComponent> components;
    private final ProductName product;

    /**
     * Names what the summary counts.
     *
     * @param components the numbered components
     * @param product    the product that ships them
     */
    SummaryPart(List<NumberedComponent> components, ProductName product) {
        this.components = List.copyOf(components);
        this.product = product;
    }

    /**
     * Writes the part.
     *
     * @param out the notices
     */
    void write(PlainText out) {
        long licenses = this.components.stream().flatMap(SummaryPart::named).distinct().count();
        out.line(
            INDENT + counted(this.components.size(), " component") + " under " + counted(licenses, " license")
                + ':'
        ).blank();
        Map<String, Long> counts = this.components.stream()
            .collect(Collectors.groupingBy(NumberedComponent::license, Collectors.counting()));
        int width = String.valueOf(this.components.size()).length();
        int end = PlainText.WIDTH - 1 - width - COMPONENTS.length();
        counts.entrySet().stream().sorted(
            Map.Entry.<String, Long>comparingByValue().reversed()
                .thenComparing(Map.Entry::getKey, String.CASE_INSENSITIVE_ORDER)
                .thenComparing(Map.Entry::getKey)
        ).forEach(
            license -> {
                List<String> lines = PlainText.leader(ROW, license.getKey(), end);
                out.lines(lines.subList(0, lines.size() - 1)).line(
                    lines.getLast() + ' ' + " ".repeat(width - String.valueOf(license.getValue()).length())
                        + counted(license.getValue(), " component")
                );
            }
        );
        this.notes().forEach(note -> out.blank().wrapped(INDENT, note));
        out.blank();
    }

    private List<String> notes() {
        String object = this.product.object();
        List<String> notes = new ArrayList<>();
        if (this.any(component -> !component.alternatives().isEmpty())) {
            notes.add(
                "Where a component is offered under a choice of licenses, the license shown is the one " + object
                    + " uses; its section names the others."
            );
        }
        if (this.any(component -> component.licenses().size() > 1)) {
            notes.add("Where a license shown joins several with AND, the component is under all of them.");
        }
        if (this.any(component -> !component.admitted())) {
            notes.add(
                "A component marked \"Not admitted\" declares no license that the license policy of " + object
                    + " admits."
            );
        }
        return notes;
    }

    private boolean any(Predicate<NumberedComponent> condition) {
        return this.components.stream().anyMatch(condition);
    }

    // The licenses a component is under, or, for one the allowlist refuses, what it declares.
    private static Stream<String> named(NumberedComponent component) {
        return component.admitted() ? component.licenses().stream() : Stream.of(component.license());
    }

    private static String counted(long count, String noun) {
        return count + noun + (count == 1 ? "" : "s");
    }
}
