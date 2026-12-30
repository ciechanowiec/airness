package eu.ciechanowiec.airness.governance;

import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.IntStream;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerException;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import lombok.experimental.UtilityClass;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;

/**
 * A small, hardened XML reader shared by the pom parsers and the Maven Central metadata parser. It
 * disables document type declarations and external entities so a hostile input cannot reach the
 * network or the filesystem, and it exposes only the direct-child navigation the callers need. A reader
 * that judges how a document is laid out reads it as a stream of events instead, because a DOM keeps
 * neither the line a node stands on nor, reliably, the whitespace between nodes.
 */
@UtilityClass
public final class Xml {

    private static final String DISALLOW_DOCTYPE = "http://apache.org/xml/features/disallow-doctype-decl";
    private static final String EXTERNAL_GENERAL = "http://xml.org/sax/features/external-general-entities";
    private static final String EXTERNAL_PARAMETER = "http://xml.org/sax/features/external-parameter-entities";

    /**
     * Reads a document as a stream of events, with document type declarations and external entities refused.
     *
     * @param content the document text
     * @return a reader positioned before the first event
     * @throws IllegalStateException when the document cannot be read
     */
    public static XMLStreamReader events(String content) {
        XMLInputFactory factory = XMLInputFactory.newFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        factory.setProperty(XMLInputFactory.IS_COALESCING, true);
        try {
            return factory.createXMLStreamReader(new StringReader(content));
        } catch (XMLStreamException exception) {
            throw new IllegalStateException("Could not parse XML", exception);
        }
    }

    /**
     * Parses a document into a tree, with document type declarations and external entities refused.
     *
     * @param content the document text
     * @return the parsed document
     * @throws IllegalStateException when the document cannot be parsed
     */
    public static Document parse(String content) {
        return read(content, DocumentBuilderFactory.newInstance());
    }

    /**
     * Parses a document as {@link #parse(String)} does and resolves its namespaces, which a tree needs to be written
     * back by {@link #written(Document)}.
     *
     * @param content the document text
     * @return the parsed document
     * @throws IllegalStateException when the document cannot be parsed or uses a prefix it doesn't declare
     */
    public static Document parseNamespaces(String content) {
        return read(content, DocumentBuilderFactory.newNSInstance());
    }

    private static Document read(String content, DocumentBuilderFactory factory) {
        try {
            factory.setFeature(DISALLOW_DOCTYPE, true);
            factory.setFeature(EXTERNAL_GENERAL, false);
            factory.setFeature(EXTERNAL_PARAMETER, false);
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            DocumentBuilder builder = factory.newDocumentBuilder();
            return builder.parse(new InputSource(new StringReader(content)));
        } catch (ParserConfigurationException | SAXException | IOException exception) {
            throw new IllegalStateException("Could not parse XML", exception);
        }
    }

    /**
     * Writes a tree back as text, with every attribute it was read with.
     *
     * @param document the tree, read with its namespaces
     * @return the text, without an XML declaration
     * @throws IllegalStateException when the tree cannot be written
     */
    public static String written(Document document) {
        TransformerFactory factory = TransformerFactory.newInstance();
        StringWriter text = new StringWriter();
        try {
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_STYLESHEET, "");
            Transformer transformer = factory.newTransformer();
            transformer.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "yes");
            transformer.transform(new DOMSource(document), new StreamResult(text));
            return text.toString();
        } catch (TransformerException exception) {
            throw new IllegalStateException("Could not write XML", exception);
        }
    }

    /**
     * The direct child elements of a node that carry a tag, in document order.
     *
     * @param parent the node whose children are read
     * @param tag    the tag the children carry
     * @return the matching children, none when no child carries the tag
     */
    public static List<Element> children(Node parent, String tag) {
        NodeList nodes = parent.getChildNodes();
        return IntStream.range(0, nodes.getLength())
            .mapToObj(nodes::item)
            .filter(node -> node.getNodeType() == Node.ELEMENT_NODE)
            .map(Element.class::cast)
            .filter(element -> element.getTagName().equals(tag))
            .toList();
    }

    /**
     * The first direct child element of a node that carries a tag.
     *
     * @param parent the node whose children are read
     * @param tag    the tag the child carries
     * @return the first matching child, empty when no child carries the tag
     */
    public static Optional<Element> firstChild(Node parent, String tag) {
        return children(parent, tag).stream().findFirst();
    }

    /**
     * The stripped text of the first direct child element of a node that carries a tag.
     *
     * @param parent the node whose children are read
     * @param tag    the tag the child carries
     * @return the text, empty when no child carries the tag
     */
    public static Optional<String> text(Node parent, String tag) {
        return firstChild(parent, tag)
            .map(element -> Objects.requireNonNull(element.getTextContent()).strip());
    }

    /**
     * The stripped text of the {@code id} child of a node, such as the id of a plugin execution.
     *
     * @param parent the node whose {@code id} child is read
     * @return the id, empty when the node has none
     */
    public static String idTextOrEmpty(Node parent) {
        List<Element> found = children(parent, "id");
        return found.isEmpty()
            ? ""
            : Objects.requireNonNull(found.getFirst().getTextContent()).strip();
    }
}
