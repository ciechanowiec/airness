package eu.ciechanowiec.airness.governance.pmd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.ProjectFiles;
import eu.ciechanowiec.airness.governance.SelfModules;
import java.nio.file.Files;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.SneakyThrows;
import net.sourceforge.pmd.PMDConfiguration;
import net.sourceforge.pmd.PmdAnalysis;
import net.sourceforge.pmd.lang.rule.Rule;
import net.sourceforge.pmd.lang.rule.RuleSet;
import org.junit.jupiter.api.Test;

class EarlyInventoryTest {

    private static final String INVENTORY = "airness-governance/src/test/resources/analysis-coverage.tsv";
    private static final String PMD_RULES
        = "airness-config/src/main/resources/eu/ciechanowiec/airness/static_code_analysis/pmd.xml";

    @Test
    @SneakyThrows
    void inventoriesTheExpandedPmdCategoriesIncludingCustomRules() {
        List<String> lines = Files.readAllLines(SelfModules.repository().resolve(INVENTORY));
        Set<String> recorded = lines.stream().filter(line -> line.startsWith("PMD\t"))
            .map(EarlyInventoryTest::ruleName).collect(Collectors.toSet());
        try (PmdAnalysis analysis = PmdAnalysis.create(new PMDConfiguration())) {
            RuleSet rules = analysis.newRuleSetLoader().loadFromString(
                PMD_RULES, Files.readString(SelfModules.repository().resolve(PMD_RULES))
            );
            Set<String> enabled = rules.getRules().stream().map(Rule::getName).collect(Collectors.toSet());
            assertEquals(enabled, recorded, "a category or version change requires a fresh coverage audit");
        }
    }

    @Test
    @SneakyThrows
    void pinsTheAuditToTheConfiguredAnalyzerVersions() {
        String inventory = Files.readString(SelfModules.repository().resolve(INVENTORY));
        for (String property : List.of("pmd.version", "checkstyle.version")) {
            assertTrue(
                inventory.contains(ProjectFiles.property(ProjectFiles.rootPom(), property)),
                () -> property + " changed: refresh the analyzer inventory and differential evidence"
            );
        }
    }

    private static String ruleName(String line) {
        int start = line.indexOf('\t') + 1;
        int end = line.indexOf('\t', start);
        return line.substring(start, end);
    }
}
