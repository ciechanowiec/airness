package eu.ciechanowiec.airness.governance.maven;

import eu.ciechanowiec.airness.governance.Xml;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;

/**
 * The project models the {@link VersionReferences} tests judge, built around one dependency on commons-text.
 */
@UtilityClass
final class VersionReferenceFixtures {

    static final String VERSION = "1.14.0";
    static final String LITERAL = "Replace <version>1.14.0</version> of org.apache.commons:commons-text "
        + "with ${commons-text.version} declared in this project's properties; every version that pins an "
        + "artifact reads a property of the project's own";
    static final String DEPENDENCY = """
        <groupId>org.apache.commons</groupId>
        <artifactId>commons-text</artifactId>
        <version>%s</version>
        """;
    // The property every fixture's project declares, besides the names a test adds.
    private static final String DECLARED = "text.version";

    static List<String> problems(String body, String... declared) {
        Set<String> names = Stream.concat(Stream.of(DECLARED), Stream.of(declared)).collect(Collectors.toSet());
        String pom = "<project>" + body + "</project>";
        return VersionReferences.problems(Xml.parse(pom).getDocumentElement(), names).toList();
    }

    static String dependencies(String version) {
        return "<dependencies><dependency>" + DEPENDENCY.formatted(version) + "</dependency></dependencies>";
    }

    static String build(String body) {
        return "<build>" + body + "</build>";
    }

    static String antrun() {
        return "<plugin><artifactId>maven-antrun-plugin</artifactId><version>3.2.0</version></plugin>";
    }
}
