package eu.ciechanowiec.airness.maven.scanner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import lombok.SneakyThrows;
import org.apache.maven.project.MavenProject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TestPackageFindingsTest {

    private static final String PROBE = "org.sample.probe";
    private static final String FAILURE = "org.sample.failure";
    private static final String MAIN = "main";
    private static final String TEST = "test";

    @Test
    @SneakyThrows
    void setsAsideAndRemovesAFindingOnAPackageThatOnlyTestsHold(@TempDir Path directory) {
        TestPackageFindings findings = findings(directory, List.of(), List.of(PROBE));
        Path report = report(directory, exceptionPackage(PROBE));
        assertFalse(findings.remain(report));
        assertFalse(Files.readString(report).contains(PROBE));
    }

    @Test
    @SneakyThrows
    void keepsAFindingOnAPackageThatProductionSourcesAlsoHold(@TempDir Path directory) {
        TestPackageFindings findings = findings(directory, List.of(FAILURE), List.of(FAILURE));
        Path report = report(directory, exceptionPackage(FAILURE));
        assertTrue(findings.remain(report));
        assertTrue(Files.readString(report).contains(FAILURE));
    }

    @Test
    void keepsAFindingOnAPackageThatNoSourceRootHolds(@TempDir Path directory) {
        TestPackageFindings findings = findings(directory, List.of(), List.of());
        assertTrue(findings.remain(report(directory, exceptionPackage(PROBE))));
    }

    @Test
    @SneakyThrows
    void keepsEveryOtherFindingBesideTheOnesSetAside(@TempDir Path directory) {
        TestPackageFindings findings = findings(directory, List.of(), List.of(PROBE));
        String questionable = """
            {"ruleId": "QuestionableName", "message": {"text": "Package 'org.sample.probe' is questionable"}}""";
        Path report = report(directory, exceptionPackage(PROBE) + ",\n" + questionable);
        assertTrue(findings.remain(report));
        assertTrue(Files.readString(report).contains("\"ruleId\": \"QuestionableName\""), "Qodana's layout");
        assertEquals(
            List.of("unknown file QuestionableName: Package 'org.sample.probe' is questionable"),
            new SarifFindings(report).listed()
        );
    }

    @Test
    @SneakyThrows
    void takesTheSourceRootsOfEveryModuleOfTheReactor(@TempDir Path directory) {
        TestPackageFindings declared = findings(directory, List.of(), List.of(PROBE));
        MavenProject module = new MavenProject();
        declared.production().forEach(root -> module.addCompileSourceRoot(root.toString()));
        declared.tests().forEach(root -> module.addTestCompileSourceRoot(root.toString()));
        TestPackageFindings findings = TestPackageFindings.of(List.of(module));
        assertEquals(declared, findings);
        assertFalse(findings.remain(report(directory, exceptionPackage(PROBE))));
    }

    @Test
    void refusesAReportThatIsNoJson(@TempDir Path directory) {
        TestPackageFindings findings = findings(directory, List.of(), List.of());
        Path report = report(directory, "not json");
        assertThrows(UncheckedIOException.class, () -> findings.remain(report));
    }

    @Test
    void refusesAReportThatCannotBeRead(@TempDir Path directory) {
        TestPackageFindings findings = findings(directory, List.of(), List.of());
        Path absent = directory.resolve("absent.sarif.json");
        assertThrows(UncheckedIOException.class, () -> findings.remain(absent));
    }

    private static TestPackageFindings findings(Path directory, List<String> production, List<String> tests) {
        Path main = directory.resolve(MAIN);
        Path test = directory.resolve(TEST);
        production.forEach(name -> source(main, name));
        tests.forEach(name -> source(test, name));
        return new TestPackageFindings(List.of(main), List.of(test));
    }

    @SneakyThrows
    private static void source(Path root, String name) {
        Path holder = Files.createDirectories(root.resolve(name.replace('.', '/')));
        Files.writeString(holder.resolve("Probe.java"), "package " + name + ";\n");
    }

    private static String exceptionPackage(String name) {
        return """
            {"ruleId": "ExceptionPackage", "message": {"text": "Package '%s' contains only exception classes"}}"""
            .formatted(name);
    }

    @SneakyThrows
    private static Path report(Path directory, String results) {
        return Files.writeString(
            directory.resolve("qodana.sarif.json"), "{\"runs\": [{\"results\": [" + results + "]}]}"
        );
    }
}
