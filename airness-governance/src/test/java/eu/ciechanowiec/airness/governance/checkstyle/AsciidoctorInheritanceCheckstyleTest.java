package eu.ciechanowiec.airness.governance.checkstyle;

import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.checkstyle.CheckstyleConfigurationTest.Fixture;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AsciidoctorInheritanceCheckstyleTest {

    @Test
    void permitsTheAsciidoctorTreeExtensionPoint(@TempDir Path directory) {
        Fixture fixture = new Fixture(
            "Sample.java", "final class Sample extends Treeprocessor {}", "Inheritance is allowed", 1
        );
        assertTrue(
            CheckstyleConfigurationTest.inspect(directory, fixture, false).stream()
                .noneMatch(finding -> finding.matches(fixture)),
            "AsciidoctorJ registers a Java tree extension through its abstract Treeprocessor base"
        );
    }

    @Test
    void refusesUnrelatedTreeProcessorBases(@TempDir Path directory) {
        List<Fixture> fixtures = List.of(
            extending("CustomTreeprocessor"),
            extending("TreeprocessorExtension"),
            extending("CustomBase")
        );
        for (Fixture fixture : fixtures) {
            assertTrue(
                CheckstyleConfigurationTest.inspect(directory, fixture, false).stream()
                    .anyMatch(finding -> finding.matches(fixture)),
                () -> "the Treeprocessor exception must not allow " + fixture.source()
            );
        }
    }

    private static Fixture extending(String base) {
        return new Fixture(
            "Sample.java", "final class Sample extends %s {}".formatted(base), "Inheritance is allowed", 1
        );
    }
}
