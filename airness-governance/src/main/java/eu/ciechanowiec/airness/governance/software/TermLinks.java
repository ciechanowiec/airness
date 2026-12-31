package eu.ciechanowiec.airness.governance.software;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lombok.experimental.UtilityClass;

/**
 * Links each defined term to its definition at the first mention in every paragraph, list item and prose table cell,
 * as the writing guideline asks, so the template states each term in plain words.
 */
@UtilityClass
final class TermLinks {

    // The longer terms stand before the ones they contain.
    private static final List<Term> TERMS = List.of(
        Term.of("included-components", "included components?"), Term.of("development-components", "development tools?"),
        Term.of("direct-dependency", "direct dependenc(?:y|ies)"),
        Term.of("transitive-dependency", "transitive dependenc(?:y|ies)"),
        Term.of("bundled-component", "bundled components?"), Term.of("vulnerability", "[Vv]ulnerabilit(?:y|ies)"),
        Term.of("container-image", "container images?"), Term.of("base-image", "base images?"),
        Term.of("allowed-licenses", "list of allowed licenses"), Term.of("distribution", "distribut(?:ion|ed)"),
        Term.of("permissive", "permissive licenses?"), Term.of("weak-copyleft-license", "weak copyleft licenses?"),
        Term.of("component", "[Cc]omponents?"), Term.of("build", "(?:(?<=[Tt]he )|(?<=its ))build")
    );
    // An anchor with the term it defines, a link, code, the name of the project, and a name in italics.
    private static final Pattern KEPT = Pattern.compile(
        "\\[\\[[^\\]]+]](?:_[^_]+_)?|xref:#[^\\[]+\\[[^\\]]*]|https?://[^\\[\\s]+\\[[^\\]]*]|`[^`]+`"
            + "|\\+[^+]+\\+|pass:\\[[^\\]]*]|_[A-Z][^_]*_"
    );
    // A block whose content nobody may change, from one delimiter to the next, or a single line.
    private static final Pattern UNIT = Pattern.compile("(?m)^(_{4}|\\.{4,}|-{4,}|\\+{4})$(?s:.*?)^\\1$|^.+$");
    private static final Pattern SECTION = Pattern.compile("(?m)^(\\[\\[[^\\]]+]])\\n=+ ");
    private static final Pattern NO_PROSE = Pattern.compile(
        "\\.[^. ].*|[=:|].*|\\[[^\\[].*|image::.*|\\[\\[[^\\]]+]]|//.*|\\+|ifn?def.*|endif.*|\\.+ \\*[^*]+\\*"
    );
    private static final Pattern ANCHOR = Pattern.compile("\\[\\[([^\\]]+)]]");
    private static final Pattern CELLS = Pattern.compile("(?<!\\\\)\\|");
    private static final String ROW = "| ";
    private static final String COMPONENT_ROW = "[[component-";
    private static final int LABEL_WORDS = 4;

    /**
     * Links the terms of a document.
     *
     * @param document the document
     * @return the document with its links
     */
    static String linked(String document) {
        Set<String> defined = ANCHOR.matcher(document).results().map(anchor -> anchor.group(1))
            .collect(Collectors.toUnmodifiableSet());
        List<Term> known = TERMS.stream().filter(term -> defined.contains(term.anchor())).toList();
        NavigableMap<Integer, String> sections = SECTION.matcher(document).results().collect(
            Collectors.toMap(MatchResult::start, heading -> heading.group(1), (first, _) -> first, TreeMap::new)
        );
        return UNIT.matcher(document).replaceAll(
            unit -> {
                String text = unit.group();
                String section = Optional.ofNullable(sections.floorEntry(unit.start())).map(Map.Entry::getValue)
                    .orElse("");
                return Matcher.quoteReplacement(text.contains("\n") ? text : line(text, elsewhere(known, section)));
            }
        );
    }

    // A link to the section it stands in leads nowhere.
    private static List<Term> elsewhere(List<Term> terms, String section) {
        return terms.stream().filter(term -> !section.equals(term.definition())).toList();
    }

    private static String line(String line, List<Term> terms) {
        if (line.startsWith(ROW) && !line.contains(COMPONENT_ROW)) {
            return Arrays.stream(CELLS.split(line, -1)).map(cell -> cell(cell, terms)).collect(Collectors.joining("|"));
        }
        return line.isBlank() || NO_PROSE.matcher(line).matches() ? line : scope(line, terms);
    }

    private static String cell(String cell, List<Term> terms) {
        return cell.isBlank() || cell.strip().split("\\s+", -1).length <= LABEL_WORDS ? cell : scope(cell, terms);
    }

    private static String scope(String text, List<Term> terms) {
        String linked = text;
        for (Term term : terms) {
            linked = linked.contains(term.definition()) ? linked : term.linked(linked);
        }
        return linked;
    }

    /**
     * A defined term.
     *
     * @param anchor  the anchor of its definition
     * @param wording the forms the text uses it in
     */
    private record Term(String anchor, Pattern wording) {

        static Term of(String anchor, String wording) {
            return new Term(anchor, Pattern.compile("\\b" + wording + "\\b"));
        }

        String definition() {
            return "[[" + this.anchor + "]]";
        }

        String linked(String text) {
            List<MatchResult> kept = KEPT.matcher(text).results().toList();
            Matcher mention = this.wording.matcher(text);
            while (mention.find()) {
                int start = mention.start();
                if (kept.stream().noneMatch(span -> span.start() <= start && start < span.end())) {
                    return text.substring(0, start) + "xref:#" + this.anchor + '[' + mention.group() + ']'
                        + text.substring(mention.end());
                }
            }
            return text;
        }
    }
}
