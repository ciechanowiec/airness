package eu.ciechanowiec.airness.governance.pmd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.Justification;
import eu.ciechanowiec.airness.governance.SelfModules;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import javax.xml.parsers.DocumentBuilderFactory;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

/**
 * Holds every setting the shipped Java analyzers give a rule that measures a cap to a clause of the guideline.
 *
 * <p>The guideline says a cap is never raised, and the harness once relaxed caps the guideline never allowed: an
 * injected constructor and every test constructor passed the parameter cap with no limit, and nothing compared
 * the two. Each threshold, scope, exemption and suppression filter of those rules is a row of
 * {@code cap-exceptions.tsv}, beside the clause that allows it, quoted from the guideline. A new setting without a
 * row fails here, so does a row no setting answers, and so does a clause the guideline no longer holds.
 *
 * <p>The rules are the ones measuring what the guideline caps: file and callable length, parameters, cyclomatic
 * complexity, nesting, line length and bare numbers. A rule left at its defaults is a row of its own, so a rule
 * added or emptied is noticed too.
 */
@Justification(
    "A test of the shipped analyzer configuration, which reads it through the fixtures the root package shares"
        + " with every area. It sits with the other analyzer tests, so its only tie is that package."
)
@SuppressWarnings("ClassOnlyUsedInOnePackage")
class CapExceptionsTest {

    private static final String ANALYSIS
        = "airness-config/src/main/resources/eu/ciechanowiec/airness/static_code_analysis/";
    private static final String GUIDELINE = "README-guideline-software-project.adoc";
    private static final String INVENTORY = "cap-exceptions.tsv";
    private static final String CHECKSTYLE = "checkstyle";
    private static final String PMD = "pmd";
    private static final String PROPERTY = "property";
    private static final String NAME = "name";
    private static final String VALUE = "value";
    private static final String CHECKS = "checks";
    private static final String SUPPRESSION = "Suppress";
    private static final String DEFAULTS = "(defaults)";
    private static final String SEPARATOR = "\t";
    private static final int COLUMNS = 4;
    private static final Set<String> CHECKSTYLE_CAPS = Set.of(
        "FileLength", "LineLength", "MethodLength", "ParameterNumber", "RecordComponentNumber",
        "CyclomaticComplexity", "MagicNumber", "NestedIfDepth", "NestedForDepth", "NestedTryDepth"
    );
    private static final Set<String> PMD_CAPS = Set.of(
        "CyclomaticComplexity", "ExcessiveParameterList", "AvoidLiteralsInIfCondition"
    );
    private static final Pattern LIST = Pattern.compile("[|,]");
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    @Test
    void listsEverySettingOfACapRuleAndNothingElse() {
        Set<String> configured = Stream.concat(checkstyle().stream(), pmd().stream())
            .collect(Collectors.toCollection(TreeSet::new));

        assertEquals(inventory().keySet(), configured, "every cap setting has a row, and every row a setting");
    }

    @Test
    void allowsEverySettingByAClauseTheGuidelineHolds() {
        String guideline = read(SelfModules.repository().resolve(GUIDELINE));

        assertEquals(
            List.of(),
            inventory().entrySet().stream().filter(row -> !guideline.contains(row.getValue()))
                .map(row -> row.getKey() + " cites a clause the guideline does not hold: " + row.getValue()).toList(),
            "a cap exception stands only on a clause of the guideline"
        );
    }

    @Test
    void readsTheSettingsItHoldsToTheGuideline() {
        assertTrue(
            checkstyle().contains("checkstyle\tParameterNumber\tmax=4"),
            "a check that read no setting proves nothing about the configuration"
        );
        assertTrue(pmd().contains("pmd\tExcessiveParameterList\tminimum=5"), "the PMD rule set is read too");
    }

    private static Set<String> checkstyle() {
        NodeList modules = document(CHECKSTYLE + ".xml").getElementsByTagName("module");
        return elements(modules).flatMap(CapExceptionsTest::checkstyleRows)
            .collect(Collectors.toCollection(TreeSet::new));
    }

    private static Stream<String> checkstyleRows(Element module) {
        String rule = module.getAttribute(NAME);
        return CHECKSTYLE_CAPS.contains(rule) ? settings(CHECKSTYLE, rule, properties(module))
            : suppressions(rule, properties(module));
    }

    // A suppression filter that names a cap check, as a row of each check it names, scoped as the filter scopes it.
    private static Stream<String> suppressions(String filter, Map<String, String> settings) {
        String checks = settings.getOrDefault(CHECKS, "");
        if (!filter.startsWith(SUPPRESSION) || checks.isEmpty()) {
            return Stream.empty();
        }
        String scope = settings.entrySet().stream().filter(entry -> !CHECKS.equals(entry.getKey()))
            .map(entry -> entry.getKey() + '=' + entry.getValue()).collect(Collectors.joining("; "));
        return LIST.splitAsStream(checks).map(String::strip).filter(CHECKSTYLE_CAPS::contains)
            .map(check -> row(CHECKSTYLE, check, "suppressed where " + scope));
    }

    private static Set<String> pmd() {
        NodeList rules = document(PMD + ".xml").getElementsByTagName("rule");
        return elements(rules).flatMap(CapExceptionsTest::pmdRows).collect(Collectors.toCollection(TreeSet::new));
    }

    private static Stream<String> pmdRows(Element rule) {
        String reference = rule.getAttribute("ref");
        String name = reference.substring(reference.lastIndexOf('/') + 1);
        return PMD_CAPS.contains(name) ? settings(PMD, name, properties(rule)) : Stream.empty();
    }

    private static Stream<String> settings(String tool, String rule, Map<String, String> settings) {
        return settings.isEmpty() ? Stream.of(row(tool, rule, DEFAULTS))
            : settings.entrySet().stream().map(entry -> row(tool, rule, entry.getKey() + '=' + entry.getValue()));
    }

    // A Checkstyle module names its properties as its own children, and a PMD rule inside its properties element.
    // A module nested inside another keeps its own.
    private static Map<String, String> properties(Element parent) {
        return children(parent).flatMap(
            child -> "properties".equals(child.getTagName()) ? children(child)
                : Stream.of(child)
        ).filter(child -> PROPERTY.equals(child.getTagName())).collect(
            Collectors.toMap(
                property -> property.getAttribute(NAME),
                property -> WHITESPACE.matcher(property.getAttribute(VALUE)).replaceAll(" ").strip()
            )
        );
    }

    private static String row(String tool, String rule, String setting) {
        return String.join(SEPARATOR, tool, rule, setting);
    }

    private static Stream<Element> children(Element parent) {
        NodeList nodes = parent.getChildNodes();
        return IntStream.range(0, nodes.getLength()).mapToObj(nodes::item).filter(Element.class::isInstance)
            .map(Element.class::cast);
    }

    private static Stream<Element> elements(NodeList nodes) {
        return IntStream.range(0, nodes.getLength()).mapToObj(nodes::item).map(Element.class::cast);
    }

    // Keyed by tool, rule and setting, each with the clause that allows it. A comment line and the header are
    // left out.
    @SneakyThrows
    private static Map<String, String> inventory() {
        Path file = Path.of(Objects.requireNonNull(CapExceptionsTest.class.getResource("/" + INVENTORY)).toURI());
        return Files.readAllLines(file).stream().filter(line -> !line.startsWith("#") && !line.startsWith("tool\t"))
            .map(line -> line.split(SEPARATOR, COLUMNS)).collect(
                Collectors.toMap(
                    columns -> String.join(SEPARATOR, columns[0], columns[1], columns[2]), columns -> columns[3]
                )
            );
    }

    // The configurations name a document type, whose definition is left unread: nothing here is resolved from it.
    @SneakyThrows
    private static Document document(String file) {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
        factory.setExpandEntityReferences(false);
        String content = read(SelfModules.repository().resolve(ANALYSIS + file));
        return factory.newDocumentBuilder().parse(new InputSource(new StringReader(content)));
    }

    @SneakyThrows
    private static String read(Path file) {
        return Files.readString(file);
    }
}
