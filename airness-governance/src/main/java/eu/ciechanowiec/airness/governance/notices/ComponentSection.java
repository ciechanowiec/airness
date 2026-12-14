package eu.ciechanowiec.airness.governance.notices;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The section of the notices that presents one component: its kind and full identity, the license the product takes
 * it under with where that license's full text is, the other licenses it is offered under, where its source is
 * obtained, the copyright lines read from its source and, verbatim, the license files it carries itself.
 */
final class ComponentSection {

    private static final String INDENT = "  ";
    private static final String NESTED = "    ";
    private static final String KIND = "  Kind:       ";
    private static final String LICENSE = "  License:    ";
    private static final String OFFERED = "  Also offered under:  ";
    private static final String SOURCE = "  Source:     ";

    private final Set<String> quoted;
    private final int textsPart;

    /**
     * Names what the sections refer to.
     *
     * @param quoted    the licenses whose full text the notices quote, rather than state that they have none
     * @param textsPart the number of the part that quotes them
     */
    ComponentSection(Collection<String> quoted, int textsPart) {
        this.quoted = Set.copyOf(quoted);
        this.textsPart = textsPart;
    }

    /**
     * Writes the section of one component.
     *
     * @param out      the notices
     * @param numbered the component
     */
    void write(PlainText out, NumberedComponent numbered) {
        ComponentIdentity identity = numbered.identity();
        out.line(PlainText.LIGHT_RULE).line(numbered.mark() + ' ' + identity.title()).line(PlainText.LIGHT_RULE)
            .line(KIND + identity.kind().single());
        if (identity.abbreviated()) {
            out.line(" ".repeat(KIND.length()) + identity.name());
        }
        List<String> texts = numbered.licenses().stream().filter(this.quoted::contains).toList();
        out.wrapped(LICENSE, numbered.license() + pointer(texts));
        if (!numbered.alternatives().isEmpty()) {
            out.wrapped(OFFERED, String.join(" OR ", numbered.alternatives()));
        }
        NoticeComponent component = numbered.component();
        if (!component.source().isBlank()) {
            out.wrapped(SOURCE, component.source());
        }
        Optional.ofNullable(component.notices().get(NoticeComponent.SOURCE_COPYRIGHTS)).ifPresent(
            copyrights -> copyrights(out, copyrights)
        );
        this.files(out, component, texts);
        out.blank();
    }

    // The files the component carries, each verbatim between markers, or that it carries none.
    private void files(PlainText out, NoticeComponent component, List<String> texts) {
        List<Map.Entry<String, String>> files = component.notices().entrySet().stream()
            .filter(notice -> !NoticeComponent.SOURCE_COPYRIGHTS.equals(notice.getKey()))
            .sorted(Map.Entry.comparingByKey()).toList();
        if (files.isEmpty()) {
            out.blank().wrapped(INDENT, "It carries no license file of its own" + this.textless(texts));
            return;
        }
        out.blank().line("  Files the component carries:");
        files.forEach(
            file -> out.blank().line("  ---- begin " + file.getKey() + " ----")
                .line(PlainText.normalized(file.getValue())).line("  ---- end " + file.getKey() + " ----")
        );
    }

    private String textless(List<String> texts) {
        if (texts.isEmpty()) {
            return ".";
        }
        return (texts.size() == 1 ? "; its license text is in " : "; its license texts are in ")
            + PlainText.kept("part " + this.textsPart) + '.';
    }

    private static String pointer(List<String> texts) {
        if (texts.isEmpty()) {
            return "";
        }
        List<String> anchors = texts.stream()
            .map(license -> PlainText.kept('"' + LicenseTextsPart.anchor(license) + '"')).toList();
        return (anchors.size() == 1 ? ", full text under " : ", full texts under ") + PlainText.listed(anchors);
    }

    // The entry states, in its first paragraph, where the lines were read, then lists them one per line.
    private static void copyrights(PlainText out, String entry) {
        List<String> paragraphs = List.of(PlainText.normalized(entry).split("\n\n", 2));
        out.blank().line("  Copyright notices found in the component's source files:").blank()
            .wrapped(NESTED, paragraphs.getFirst().replace('\n', ' '));
        paragraphs.stream().skip(1)
            .forEach(lines -> out.blank().lines(lines.lines().map(ComponentSection::nested).toList()));
    }

    private static String nested(String line) {
        return line.isBlank() ? "" : NESTED + line;
    }
}
