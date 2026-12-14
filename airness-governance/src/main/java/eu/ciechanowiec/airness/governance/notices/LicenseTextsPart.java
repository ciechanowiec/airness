package eu.ciechanowiec.airness.governance.notices;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SequencedMap;

/**
 * The part of the notices that quotes the full text of every license they name, once each, under an anchor a reader
 * searches for, with the components that use it.
 */
final class LicenseTextsPart {

    private static final String ANCHOR = "LICENSE TEXT: ";
    private static final String USED_BY = "Used by: ";
    private static final int LISTED = 6;

    private final SequencedMap<String, Optional<String>> texts;
    private final List<NumberedComponent> components;

    /**
     * Names the licenses and the components that use them.
     *
     * @param texts      the text of each license, empty for one that has none, in the order they are quoted
     * @param components the numbered components
     */
    LicenseTextsPart(SequencedMap<String, Optional<String>> texts, List<NumberedComponent> components) {
        this.texts = Collections.unmodifiableSequencedMap(new LinkedHashMap<>(texts));
        this.components = List.copyOf(components);
    }

    /**
     * The heading a license's text stands under, which a reader searches for.
     *
     * @param license the license
     * @return the heading
     */
    static String anchor(String license) {
        return ANCHOR + license;
    }

    /**
     * Writes the part.
     *
     * @param out the notices
     */
    void write(PlainText out) {
        out.wrapped(
            "  ", "Some canonical texts below are templates with placeholders such as " + PlainText.kept("<YEAR>")
                + " or " + PlainText.kept("<COPYRIGHT HOLDER>") + "; each component's actual holders appear in its"
                + " section in " + PlainText.kept("part 3") + '.'
        ).blank();
        for (Map.Entry<String, Optional<String>> license : this.texts.entrySet()) {
            out.line(PlainText.LIGHT_RULE).line(anchor(license.getKey())).wrapped(USED_BY, this.users(license.getKey()))
                .line(PlainText.LIGHT_RULE).blank()
                .line(license.getValue().map(CanonicalText::laidOut).orElse("This license has no text.")).blank();
        }
    }

    private String users(String license) {
        List<String> users = this.components.stream().filter(component -> component.licenses().contains(license))
            .map(NumberedComponent::mark).toList();
        if (users.size() > LISTED) {
            return users.size() + " components";
        }
        return PlainText.listed(users);
    }
}
