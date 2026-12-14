package eu.ciechanowiec.airness.governance.notices;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.ToIntFunction;
import java.util.stream.Collectors;

/**
 * The part of the notices that indexes every component by kind, each on a row of aligned columns: its number, its
 * short name, its version and its license. A name too long for its row stands on a line of its own, and the rest of
 * the row follows on the next.
 */
final class IndexPart {

    private static final String ROW = "    ";
    private static final String GAP = "  ";
    private static final int MAX_VERSION = 12;
    private static final int MAX_LICENSE = 12;

    private final List<NumberedComponent> components;

    /**
     * Names the components the index lists.
     *
     * @param components the numbered components, in their order
     */
    IndexPart(List<NumberedComponent> components) {
        this.components = List.copyOf(components);
    }

    /**
     * Writes the part.
     *
     * @param out the notices
     */
    void write(PlainText out) {
        int marks = this.widest(component -> component.mark().length(), Integer.MAX_VALUE);
        int versions = this.widest(component -> component.identity().version().length(), MAX_VERSION);
        int licenses = this.widest(component -> component.license().length(), MAX_LICENSE);
        int end = PlainText.WIDTH - licenses - GAP.length() - versions - 1;
        Map<ComponentKind, List<NumberedComponent>> kinds = this.components.stream().collect(
            Collectors.groupingBy(
                component -> component.identity().kind(), () -> new EnumMap<>(ComponentKind.class),
                Collectors.toList()
            )
        );
        kinds.forEach(
            (kind, members) -> {
                out.line(GAP + kind.group());
                members.forEach(
                    component -> {
                        String start = ROW + " ".repeat(marks - component.mark().length()) + component.mark() + GAP;
                        List<String> lines = PlainText.leader(start, component.identity().display(), end);
                        String version = component.identity().version();
                        out.lines(lines.subList(0, lines.size() - 1)).line(
                            lines.getLast() + ' ' + version + " ".repeat(Math.max(0, versions - version.length()))
                                + GAP + component.license()
                        );
                    }
                );
                out.blank();
            }
        );
    }

    // The widest value of a column, at most the limit: a wider value runs past the column rather than widening it.
    private int widest(ToIntFunction<NumberedComponent> width, int limit) {
        return this.components.stream().mapToInt(width).filter(value -> value <= limit).max().orElse(limit);
    }
}
