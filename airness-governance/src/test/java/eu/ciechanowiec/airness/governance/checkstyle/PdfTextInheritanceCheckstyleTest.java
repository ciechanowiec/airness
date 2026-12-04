package eu.ciechanowiec.airness.governance.checkstyle;

import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.checkstyle.CheckstyleConfigurationTest.Fixture;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The inheritance rule lets a class extend the PDFBox text stripper, which delivers text positions only to a
 * subclass, and refuses any other text extraction base class.
 */
class PdfTextInheritanceCheckstyleTest {

    @Test
    void permitsThePdfBoxTextPositionExtensionPoint(@TempDir Path directory) {
        Fixture fixture = new Fixture(
            "Sample.java", "final class Sample extends %s {}".formatted("PDFTextStripper"),
            "Inheritance is allowed", 1
        );
        assertTrue(
            CheckstyleConfigurationTest.inspect(directory, fixture, false).stream()
                .noneMatch(finding -> finding.matches(fixture)),
            "PDFBox delivers text positions only to a subclass of PDFTextStripper"
        );
    }

    @Test
    void refusesUnrelatedTextStripperBases(@TempDir Path directory) {
        List<Fixture> fixtures = List.of(
            new Fixture(
                "Sample.java", "final class Sample extends %s {}".formatted("CustomPDFTextStripper"),
                "Inheritance is allowed", 1
            ),
            new Fixture(
                "Sample.java", "final class Sample extends %s {}".formatted("PDFTextStripperByArea"),
                "Inheritance is allowed", 1
            ),
            new Fixture(
                "Sample.java", "final class Sample extends %s {}".formatted("PDFTextStripperExtension"),
                "Inheritance is allowed", 1
            )
        );
        for (Fixture fixture : fixtures) {
            assertTrue(
                CheckstyleConfigurationTest.inspect(directory, fixture, false).stream()
                    .anyMatch(finding -> finding.matches(fixture)),
                () -> "the PDFTextStripper exception must not allow " + fixture.source()
            );
        }
    }
}
