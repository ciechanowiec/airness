package eu.ciechanowiec.airness.governance.checkstyle.form;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.governance.checkstyle.CheckstyleRule;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PropertiesCheckstyleTest {

    private static final String RULE = "AirnessPropertyIsDelimitedByEquals";
    private static final String FILE = "sample.properties";

    @Test
    void reportsAColonOrAWhitespaceDelimiter(@TempDir Path directory) {
        List<String> lines = List.of("name:value", "name : value", "name value", "name\tvalue", "  name:value");
        assertEquals(
            List.of(), lines.stream().filter(line -> findings(directory, line) != 1).toList(),
            "each other delimiter is reported"
        );
    }

    @Test
    void leavesAnEqualsDelimiterACommentAndAContinuationAlone(@TempDir Path directory) {
        List<String> lines = List.of(
            "name=value", "name = value", "name=", "# a comment: here", "! a comment here", "",
            "name\\:part=value", "name=first \\\n    second part", "url=https\\://example.com"
        );
        assertEquals(
            List.of(), lines.stream().filter(line -> findings(directory, line) != 0).toList(),
            "no equals delimiter, comment or continuation is reported"
        );
    }

    @Test
    void readsOnlyPropertiesFiles(@TempDir Path directory) {
        assertEquals(0, CheckstyleRule.fileFindings(directory, "Sample.java", "name:value\n", RULE));
    }

    private static int findings(Path directory, String line) {
        return CheckstyleRule.fileFindings(directory, FILE, line + "\n", RULE);
    }
}
