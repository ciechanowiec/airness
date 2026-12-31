package eu.ciechanowiec.airness.governance.software;

import java.util.List;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.experimental.UtilityClass;

/**
 * Gives a chapter the content of its only section, because a single section divides nothing. Links to the section then
 * lead to the chapter.
 */
@UtilityClass
final class LoneSections {

    private static final Pattern CHAPTER = Pattern.compile("(?m)^(?=\\[\\[[^\\]]+]]\\n== )");
    private static final Pattern ANCHOR = Pattern.compile("\\[\\[([^\\]]+)]]");
    private static final Pattern SECTION = Pattern.compile("(?m)^\\[\\[([^\\]]+)]]\\n=== .*\\n\\n*");

    /**
     * Merges every single section into its chapter.
     *
     * @param document the document
     * @return the document, in which every chapter has no section or several
     */
    static String merged(String document) {
        String merged = document;
        for (String chapter : CHAPTER.split(document, -1)) {
            List<MatchResult> sections = SECTION.matcher(chapter).results().toList();
            Matcher anchor = ANCHOR.matcher(chapter);
            if (sections.size() == 1 && anchor.lookingAt()) {
                String text = SECTION.matcher(chapter).replaceFirst("");
                merged = merged.replace(chapter, text).replace(
                    "xref:#" + sections.getFirst().group(1) + '[', "xref:#" + anchor.group(1) + '['
                );
            }
        }
        return merged;
    }
}
