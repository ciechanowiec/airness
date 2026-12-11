package eu.ciechanowiec.airness.governance.checkstyle;

import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.checkstyle.CheckstyleConfigurationTest.Finding;
import eu.ciechanowiec.airness.governance.checkstyle.CheckstyleConfigurationTest.Fixture;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A hand-written bean marked {@code @Primary} in the test tree replaces the application's own bean of its type in
 * every context a test starts, so it is a substitute. Production code keeps the annotation, where it chooses
 * between two real beans.
 */
class PrimarySubstituteCheckstyleTest {

    private static final String RULE = "AirnessNeverPrimesSubstitutes";
    private static final String TEST_SOURCE = "src/test/java/example/FakeLedgers.java";
    private static final String BARE = """
        package example;
        @TestConfiguration
        final class FakeLedgers {
            @Bean
            @Primary
            Ledger ledger() {
                return new FixedLedger();
            }
        }
        """;
    private static final String QUALIFIED = """
        package example;
        @org.springframework.context.annotation.Primary
        @Component
        final class FakeLedgers implements Ledger {
        }
        """;
    private static final String NEAR_MISSES = """
        package example;
        // A @Primary bean would replace the real ledger here.
        @PrimaryKey
        final class FakeLedgers {
            String note() {
                return "@Primary";
            }
        }
        """;

    private static List<Finding> inspect(Path directory, Fixture fixture) {
        return CheckstyleConfigurationTest.inspect(directory, fixture, true);
    }

    @Test
    void reportsAPrimaryBeanMethodInTestCode(@TempDir Path directory) {
        Fixture fixture = new Fixture(TEST_SOURCE, BARE, RULE, 5);
        List<Finding> findings = inspect(directory, fixture);
        assertTrue(findings.stream().anyMatch(finding -> finding.matches(fixture)), findings::toString);
    }

    @Test
    void reportsAQualifiedPrimaryClassInTestCode(@TempDir Path directory) {
        Fixture fixture = new Fixture(TEST_SOURCE, QUALIFIED, RULE, 2);
        List<Finding> findings = inspect(directory, fixture);
        assertTrue(findings.stream().anyMatch(finding -> finding.matches(fixture)), findings::toString);
    }

    @Test
    void leavesPrimaryToProductionCode(@TempDir Path directory) {
        Fixture fixture = new Fixture("src/main/java/example/FakeLedgers.java", BARE, RULE, 5);
        List<Finding> findings = inspect(directory, fixture);
        assertTrue(findings.stream().noneMatch(finding -> finding.is(RULE)), findings::toString);
    }

    @Test
    void passesOverAMentionAndALongerName(@TempDir Path directory) {
        Fixture fixture = new Fixture(TEST_SOURCE, NEAR_MISSES, RULE, 3);
        List<Finding> findings = inspect(directory, fixture);
        assertTrue(findings.stream().noneMatch(finding -> finding.is(RULE)), findings::toString);
    }
}
