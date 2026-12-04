package eu.ciechanowiec.airness.governance.checkstyle;

import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.checkstyle.CheckstyleConfigurationTest.Fixture;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The inheritance rule lets a class extend the JDK's tree visitor through its declared hooks, and refuses any
 * other traversal base class.
 */
class TraversalInheritanceCheckstyleTest {

    @Test
    void permitsTheJdkTraversalExtensionPoint(@TempDir Path directory) {
        Fixture fixture = new Fixture(
            "Sample.java", "final class Sample extends TreeScanner<Void, Void> {}", "Inheritance is allowed", 1
        );
        assertTrue(
            CheckstyleConfigurationTest.inspect(directory, fixture, false).stream()
                .noneMatch(finding -> finding.matches(fixture)),
            "the JDK visitor is extended through its declared hooks"
        );
    }

    @Test
    void stillRefusesAnUnrelatedTraversalBaseClass(@TempDir Path directory) {
        Fixture fixture = new Fixture(
            "Sample.java", "final class Sample extends %s<Void, Void> {}".formatted("CustomTreeScanner"),
            "Inheritance is allowed", 1
        );
        assertTrue(
            CheckstyleConfigurationTest.inspect(directory, fixture, false).stream()
                .anyMatch(finding -> finding.matches(fixture)),
            "the exception names the exact JDK base class"
        );
    }
}
