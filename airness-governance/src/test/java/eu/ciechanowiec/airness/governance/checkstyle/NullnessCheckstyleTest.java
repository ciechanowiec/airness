package eu.ciechanowiec.airness.governance.checkstyle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.checkstyle.CheckstyleConfigurationTest.Finding;
import eu.ciechanowiec.airness.governance.checkstyle.CheckstyleConfigurationTest.Fixture;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class NullnessCheckstyleTest {

    @Test
    void reportsEveryNullAstShapeAndLeavesTextAlone(@TempDir Path directory) {
        Fixture absence = new Fixture(
            "Absence.java",
            """
                package example;
                final class Absence {
                    Object tests(Object left, Object right) {
                        boolean first = left == null;
                        boolean second = left != null;
                        boolean third = null == right;
                        boolean fourth = null != right;
                        if (first || second || third || fourth) {
                            return null;
                        }
                        return (null);
                    }
                }
                """,
            "AirnessAbsenceIsModelled",
            4
        );
        List<Finding> findings = CheckstyleConfigurationTest.inspect(directory, absence, false);
        long comparisons = findings.stream().filter(finding -> finding.is("AirnessAbsenceIsModelled")).count();
        long returns = findings.stream().filter(finding -> finding.is("AirnessNullIsNeverReturned")).count();
        assertEquals(4, comparisons, "all four null comparison directions are reported");
        assertEquals(2, returns, "bare and parenthesised null returns are reported");
    }

    @Test
    void leavesAPatternSwitchWithoutANullCaseToTheNullnessChecker(@TempDir Path directory) {
        Fixture marked = new Fixture(
            "Shape.java",
            """
                package example;
                final class Shape {
                    String describe(Object shape) {
                        return switch (shape) {
                            case String text -> text;
                            default -> "other";
                        };
                    }
                }
                """,
            "MissingNullCaseInSwitch",
            4
        );
        List<Finding> findings = CheckstyleConfigurationTest.inspect(directory, marked, false);
        assertTrue(
            findings.stream().noneMatch(finding -> finding.is("MissingNullCaseInSwitch")),
            () -> "a case null is unreachable in a null-marked package, but reported " + findings
        );
    }
}
