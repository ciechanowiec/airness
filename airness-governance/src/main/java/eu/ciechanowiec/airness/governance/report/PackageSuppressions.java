package eu.ciechanowiec.airness.governance.report;

import eu.ciechanowiec.airness.governance.Repository;
import eu.ciechanowiec.airness.governance.Xml;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Stream;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/**
 * The entries of a suppression document read as the package URLs and advisories they name.
 *
 * <p>Dependency-Check reads a suppression document for the dependencies of a module, while the entries Airness
 * records for its dev container, and a module's entries for a runtime of its build or its images, excuse findings
 * in packages no module depends on. Those entries are judged apart from the scan.
 */
public final class PackageSuppressions {

    private static final String SUPPRESS = "suppress";
    private static final String UNTIL = "until";
    private static final int DATE_LENGTH = 10;

    private final Document document;

    /**
     * Reads one suppression document.
     *
     * @param document the file
     */
    public PackageSuppressions(Path document) {
        this(Xml.parseNamespaces(Repository.read(document)));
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
        return new PackageSuppressions(Xml.parseNamespaces(text));
    }

    /**
     * Every entry, as far as an entry that excuses a package by its package URL is read.
     *
     * @return the entries, in the order the document holds them
     */
    public List<SuppressionEntry> entries() {
        return suppressions(this.document).stream().map(PackageSuppressions::entry).toList();
    }

    /**
     * The entries that still excuse anything: every one but those whose {@code until} date, or else their group's, has
     * come, as Dependency-Check reads it.
     *
     * @param today the date
     * @return the entries, in the order the document holds them
     */
    public List<SuppressionEntry> inForce(LocalDate today) {
        return suppressions(this.document).stream().filter(
            element -> until(element).filter(end -> !today.isBefore(end))
                .isEmpty()
        ).map(PackageSuppressions::entry).toList();
    }

    private static Optional<LocalDate> until(Element element) {
        // A schema date may end in a time zone, which no date is told apart by here.
        return Stream.of(element, element.getParentNode()).filter(Element.class::isInstance).map(Element.class::cast)
            .map(holder -> holder.getAttribute(UNTIL).strip()).filter(date -> !date.isEmpty())
            .map(date -> LocalDate.parse(date.substring(0, Math.min(DATE_LENGTH, date.length())))).findFirst();
    }

    /**
     * The document without the entries another check applies, for Dependency-Check, which fails on an entry that
     * excuses nothing it scanned.
     *
     * @param withheld whether an entry is left out
     * @return the document's text without those entries and without a group they leave empty
     */
    public String without(Predicate<SuppressionEntry> withheld) {
        Document kept = (Document) this.document.cloneNode(true);
        suppressions(kept).stream().filter(element -> withheld.test(entry(element)))
            .forEach(PackageSuppressions::remove);
        return Xml.written(kept);
    }

    private static void remove(Element element) {
        Node parent = Objects.requireNonNull(element.getParentNode());
        parent.removeChild(element);
        boolean emptied = SuppressionDocument.children(parent).findAny().isEmpty();
        if (emptied && !parent.isSameNode(element.getOwnerDocument().getDocumentElement())) {
            Objects.requireNonNull(parent.getParentNode()).removeChild(parent);
        }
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
