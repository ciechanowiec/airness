package eu.ciechanowiec.airness.governance.report;

import eu.ciechanowiec.airness.governance.Xml;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

/**
 * The entries of a suppression document read as the package URLs and advisories they name.
 *
 * <p>Dependency-Check reads a suppression document for the dependencies of a module, while the entries Airness
 * records for its dev container excuse findings in packages no module depends on. Those entries are judged apart
 * from the scan.
 */
public final class PackageSuppressions {

    private static final String SUPPRESS = "suppress";

    private final Document document;

    /**
     * Reads one suppression document.
     *
     * @param document the file
     */
    public PackageSuppressions(Path document) {
        this(SuppressionDocument.read(document));
    }

    private PackageSuppressions(Document document) {
        this.document = document;
    }

    /**
     * Reads one suppression document from its text, such as one a release carries on its class path.
     *
     * @param text the document
     * @return the document's entries
     */
    public static PackageSuppressions parsed(String text) {
        return new PackageSuppressions(Xml.parse(text));
    }

    /**
     * Every entry, as far as an entry that excuses a package by its package URL is read.
     *
     * @return the entries, in the order the document holds them
     */
    public List<SuppressionEntry> entries() {
        return suppressions(this.document).stream().map(PackageSuppressions::entry).toList();
    }

    private static List<Element> suppressions(Document document) {
        return SuppressionDocument.elements(document.getElementsByTagName("*"))
            .filter(element -> SUPPRESS.equals(SuppressionDocument.name(element))).toList();
    }

    private static SuppressionEntry entry(Element entry) {
        Optional<String> packageUrl = SuppressionDocument.children(entry)
            .filter(element -> "packageUrl".equals(SuppressionDocument.name(element)))
            .filter(element -> !SuppressionDocument.regex(element)).map(SuppressionDocument::text)
            .filter(text -> !text.isEmpty()).findFirst();
        List<String> advisories = SuppressionDocument.children(entry)
            .filter(element -> SuppressionDocument.ADVISORY.contains(SuppressionDocument.name(element)))
            .map(SuppressionDocument::text).filter(text -> !text.isEmpty()).toList();
        return new SuppressionEntry(packageUrl, advisories, SuppressionDocument.noteText(entry));
    }
}
