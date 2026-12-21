package eu.ciechanowiec.airness.governance.checkstyle;

import com.puppycrawl.tools.checkstyle.Checker;
import com.puppycrawl.tools.checkstyle.DefaultConfiguration;
import eu.ciechanowiec.airness.governance.ProjectFiles;
import eu.ciechanowiec.airness.governance.SelfModules;
import eu.ciechanowiec.airness.governance.Xml;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

@UtilityClass
public final class CheckstyleRule {

    private static final String CONFIGURATION
        = "airness-config/src/main/resources/eu/ciechanowiec/airness/static_code_analysis/checkstyle.xml";
    private static final String DOCTYPE = "<!DOCTYPE";

    @SneakyThrows
    public static int findings(Path directory, String source, String rule, String queryMarker) {
        DefaultConfiguration ruleConfiguration = new DefaultConfiguration("MatchXpath");
        ruleConfiguration.addProperty("id", rule);
        ruleConfiguration.addProperty("query", query(rule, queryMarker));
        return findings(directory, source, ruleConfiguration);
    }

    public static int findings(Path directory, String source, String rule) {
        return findings(directory, source, configured(rule));
    }

    @SneakyThrows
    private static int findings(
        Path directory, String source, DefaultConfiguration ruleConfiguration
    ) {
        DefaultConfiguration walkerConfiguration = new DefaultConfiguration("TreeWalker");
        walkerConfiguration.addChild(ruleConfiguration);
        walkerConfiguration.addChild(new DefaultConfiguration("SuppressWarningsHolder"));
        DefaultConfiguration checkerConfiguration = new DefaultConfiguration("Checker");
        checkerConfiguration.addChild(walkerConfiguration);
        checkerConfiguration.addChild(new DefaultConfiguration("SuppressWarningsFilter"));
        return processed(checkerConfiguration, Files.writeString(directory.resolve("Sample.java"), source));
    }

    /**
     * Counts what a rule of the checker itself, one that reads a whole file rather than its syntax tree,
     * reports in a file of the given name.
     *
     * @param directory where the file is written
     * @param name      the name of the file, whose extension decides which rules read it
     * @param content   what the file holds
     * @param rule      the id of the rule
     * @return the number of findings
     */
    @SneakyThrows
    public static int fileFindings(Path directory, String name, String content, String rule) {
        DefaultConfiguration checkerConfiguration = new DefaultConfiguration("Checker");
        checkerConfiguration.addChild(configured(rule));
        return processed(checkerConfiguration, Files.writeString(directory.resolve(name), content));
    }

    private static DefaultConfiguration configured(String rule) {
        Element module = ProjectFiles.descendants(configuration(), "module")
            .filter(candidate -> !candidate.getAttribute("name").startsWith("Suppression"))
            .filter(candidate -> rule.equals(property(candidate, "id")) || unnamedModule(candidate, rule))
            .reduce(
                (_, _) -> {
                    throw new IllegalStateException("Several modules matched " + rule);
                }
            ).orElseThrow(() -> new IllegalStateException("No module matched " + rule));
        DefaultConfiguration ruleConfiguration = new DefaultConfiguration(module.getAttribute("name"));
        Xml.children(module, "property").forEach(
            property -> ruleConfiguration.addProperty(
                property.getAttribute("name"), property.getAttribute("value")
            )
        );
        return ruleConfiguration;
    }

    @SneakyThrows
    private static int processed(DefaultConfiguration checkerConfiguration, Path file) {
        Checker checker = new Checker();
        checker.setModuleClassLoader(CheckstyleRule.class.getClassLoader());
        try {
            checker.configure(checkerConfiguration);
            return checker.process(List.of(file.toFile()));
        } finally {
            checker.destroy();
        }
    }

    private static boolean unnamedModule(Element module, String name) {
        return property(module, "id").isEmpty() && name.equals(module.getAttribute("name"));
    }

    private static String query(String rule, String queryMarker) {
        return ProjectFiles.descendants(configuration(), "module")
            .filter(module -> "MatchXpath".equals(module.getAttribute("name")))
            .filter(module -> rule.equals(property(module, "id")))
            .map(module -> property(module, "query"))
            .filter(query -> query.contains(queryMarker))
            .reduce(
                (_, _) -> {
                    throw new IllegalStateException("Several queries matched " + rule + " and " + queryMarker);
                }
            ).orElseThrow(() -> new IllegalStateException("No query matched " + rule + " and " + queryMarker));
    }

    @SneakyThrows
    private static Document configuration() {
        Path path = SelfModules.repository().resolve(CONFIGURATION);
        String content = Files.readString(path);
        int declaration = content.indexOf(DOCTYPE);
        int end = content.indexOf('>', declaration) + 1;
        String withoutDoctype = content.substring(0, declaration) + content.substring(end);
        return Xml.parse(withoutDoctype);
    }

    private static String property(Element module, String name) {
        return Xml.children(module, "property").stream()
            .filter(property -> name.equals(property.getAttribute("name")))
            .map(property -> property.getAttribute("value"))
            .findFirst()
            .orElse("");
    }
}
