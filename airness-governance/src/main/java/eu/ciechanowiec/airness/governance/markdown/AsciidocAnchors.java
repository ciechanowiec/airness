package eu.ciechanowiec.airness.governance.markdown;

import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lombok.experimental.UtilityClass;

/**
 * The fragments a link may name in an AsciiDoc document: the anchors its source declares.
 *
 * <p>An anchor is declared as {@code [[id]]}, as {@code #id} at the start of an attribute list, as an {@code id}
 * attribute, or by the {@code anchor} macro. The id a converter derives from a section title doesn't count, because
 * GitHub and Asciidoctor derive different ones, and rewording the title changes both. A declared anchor is
 * case-sensitive. A comment declares nothing, because a section commented out is gone from the page. An anchor that
 * a listing or a passthrough only shows is read like any other: telling the two apart takes a parser, and a link
 * to an example is no mistake anyone makes.
 */
@UtilityClass
final class AsciidocAnchors {

    private static final Pattern COMMENT = Pattern.compile(
        "(?m)^(/{4,})[ \\t]*$(?s:.*?)^\\1[ \\t]*$|^//(?!/).*$"
    );
    private static final List<Pattern> DECLARATIONS = List.of(
        Pattern.compile("\\[\\[([\\p{L}_:][^\\[\\],\\s]*)(?:,|]])"),
        Pattern.compile("\\[[^\\[\\]\"',:\\s#]*#([^\\[\\]\"',\\s.#%]+)"),
        Pattern.compile("[\\[,][ \\t]*id[ \\t]*=[ \\t]*[\"']?([^\"',\\]\\s]+)"),
        Pattern.compile("\\banchor:((?:(?!anchor:)[^\\[\\]\\s])++)\\[")
    );

    /**
     * Every anchor the document declares, as written.
     *
     * @param source the document's source
     * @return the anchors
     */
    static Set<String> of(CharSequence source) {
        String read = COMMENT.matcher(source).replaceAll("");
        return DECLARATIONS.stream()
            .flatMap(declaration -> declaration.matcher(read).results())
            .map(result -> result.group(1))
            .collect(Collectors.toUnmodifiableSet());
    }
}
