package eu.ciechanowiec.airness.governance.report;

import eu.ciechanowiec.airness.governance.Xml;
import java.io.StringWriter;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import javax.xml.XMLConstants;
import javax.xml.transform.TransformerConfigurationException;
import javax.xml.transform.TransformerException;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

/**
 * The entries of a suppression document read as the package URLs and advisories they name, and the document written
 * out again without some of them.
 *
 * <p>Dependency-Check reads a suppression document for the dependencies of a module, while some of its entries may
 * excuse a finding in a package no module depends on, such as one of the dev container. Those entries are judged
 * apart from the scan, which is handed the document without them.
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
     * @return the document's entries and their writer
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

    /**
     * The document without the entries a test picks, written out as XML.
     *
     * @param removed picks the entries to leave out
     * @return the remaining document
     * @throws IllegalStateException when the document cannot be written
     */
    public String without(Predicate<SuppressionEntry> removed) {
        Document copy = (Document) this.document.cloneNode(true);
        suppressions(copy).stream().filter(element -> removed.test(entry(element)))
            .forEach(element -> Objects.requireNonNull(element.getParentNode()).removeChild(element));
        try {
            TransformerFactory factory = TransformerFactory.newInstance();
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_STYLESHEET, "");
            StringWriter written = new StringWriter();
            factory.newTransformer().transform(new DOMSource(copy), new StreamResult(written));
            return written.toString();
        } catch (TransformerConfigurationException exception) {
            throw new IllegalStateException("No XML writer is available for a suppression document", exception);
        } catch (TransformerException exception) {
            throw new IllegalStateException("A suppression document cannot be written", exception);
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
