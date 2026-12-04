package eu.ciechanowiec.airness.governance.spring;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.SelfModules;
import eu.ciechanowiec.airness.governance.Xml;
import eu.ciechanowiec.airness.governance.maven.DeclaredCoordinate;
import eu.ciechanowiec.airness.governance.maven.DeclaredCoordinates;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/**
 * The freshness check reads every versioned declaration of each pom above a consumer, resolved against the
 * consumer's effective properties. A Spring Boot consumer declares its starters with no version, so both release
 * trains reach that check only through the imports of airness-parent-spring-boot, and each has to come out of the
 * same read at the exact version the root pins rather than as a range or an expression.
 */
class SpringReleaseTrainsTest {

    private static final String EXACT = "\\d+(\\.\\d+)+";

    @Test
    void theSpringParentHandsBothReleaseTrainsToTheFreshnessReadAtTheirExactPins() {
        Path repository = SelfModules.repository();
        Element properties = Xml.firstChild(root(repository.resolve("pom.xml")), "properties").orElseThrow();
        Map<String, String> pins = IntStream.range(0, properties.getChildNodes().getLength())
            .mapToObj(index -> properties.getChildNodes().item(index))
            .filter(node -> node.getNodeType() == Node.ELEMENT_NODE)
            .map(Element.class::cast)
            .collect(Collectors.toUnmodifiableMap(Element::getTagName, Element::getTextContent));
        List<DeclaredCoordinate> declared = DeclaredCoordinates.from(
            repository.resolve("airness-parent-spring-boot/pom.xml"), pins
        );
        DeclaredCoordinate platform = new DeclaredCoordinate(
            "org.springframework.boot",
            "spring-boot-dependencies",
            Xml.text(properties, "spring-boot.version").orElseThrow()
        );
        DeclaredCoordinate train = new DeclaredCoordinate(
            "org.springframework.cloud",
            "spring-cloud-dependencies",
            Xml.text(properties, "spring-cloud.version").orElseThrow()
        );
        assertAll(
            () -> assertTrue(declared.contains(platform), platform::toString),
            () -> assertTrue(declared.contains(train), train::toString),
            () -> assertTrue(platform.version().matches(EXACT), platform::version),
            () -> assertTrue(train.version().matches(EXACT), train::version)
        );
    }

    @SneakyThrows
    private static Element root(Path pom) {
        return Xml.parse(Files.readString(pom)).getDocumentElement();
    }
}
