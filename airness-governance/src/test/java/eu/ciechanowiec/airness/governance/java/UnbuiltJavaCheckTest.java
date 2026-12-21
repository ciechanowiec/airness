package eu.ciechanowiec.airness.governance.java;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.GitFixture;
import eu.ciechanowiec.airness.governance.Verdicts;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

class UnbuiltJavaCheckTest {

    private static final String SOURCE = "class Sample {\n}\n";
    private static final String UNBUILT = "no module of this build";

    @Test
    void passesSourcesUnderAClaimedDirectory() {
        Path root = new GitFixture("unbuilt-claimed").write("service/src/main/java/Sample.java", SOURCE)
            .write("service/src/test/java/SampleTest.java", SOURCE).root();
        List<Path> claimed = List.of(
            root.resolve("service/src/main/java"), root.resolve("service/src/test/java")
        );
        assertTrue(
            Verdicts.clean(List.of(new UnbuiltJavaCheck(root, claimed).findings())),
            "a source a module compiles is one its rules judge"
        );
    }

    @Test
    void reportsTheSourcesOfAModuleTheBuildLeavesOut() {
        Path root = new GitFixture("unbuilt-module").write("service/src/main/java/Sample.java", SOURCE)
            .write("tools/src/main/java/org/sample/Tool.java", SOURCE).root();
        assertEquals(
            List.of("tools/src/main/java/org/sample/Tool.java"),
            sources(new UnbuiltJavaCheck(root, List.of(root.resolve("service/src/main/java")))),
            "a module only an inactive profile declares builds nothing, so its sources are named"
        );
    }

    @Test
    void reportsASourceInADirectoryNoModuleClaims() {
        Path root = new GitFixture("unbuilt-loose").write("scripts/Report.java", SOURCE).root();
        assertEquals(
            List.of("scripts/Report.java"),
            sources(new UnbuiltJavaCheck(root, List.of())),
            "a source beside every module is judged by none of them"
        );
    }

    @Test
    void passesDataAModuleKeepsAmongItsResourcesAndItsOutput() {
        Path root = new GitFixture("unbuilt-data").write("src/test/resources/fixtures/Input.java", SOURCE)
            .write("target/generated-sources/Generated.java", SOURCE).root();
        List<Path> claimed = List.of(root.resolve("src/test/resources"), root.resolve("target"));
        assertTrue(
            Verdicts.clean(List.of(new UnbuiltJavaCheck(root, claimed).findings())),
            "a source a test reads as data, or one the build wrote, is not code the build leaves unjudged"
        );
    }

    @Test
    void readsOnlyJavaSources() {
        Path root = new GitFixture("unbuilt-other").write("scripts/report.py", "print(1)\n")
            .write("docs/Sample.java.txt", SOURCE).root();
        assertTrue(
            Verdicts.clean(List.of(new UnbuiltJavaCheck(root, List.of()).findings())),
            "a file that is not a Java source is no concern of this rule"
        );
    }

    @Test
    void comparesAClaimedDirectoryThroughALinkWithTheRootGitReports() {
        Path root = new GitFixture("unbuilt-spelling").write("src/main/java/Sample.java", SOURCE).root();
        Path spelled = root.resolve("src/../src/main/java");
        assertTrue(
            Verdicts.clean(List.of(new UnbuiltJavaCheck(root, List.of(spelled)).findings())),
            "a directory Maven spells another way is still the directory git lists the source under"
        );
    }

    // The source each offence opens with.
    private static List<String> sources(UnbuiltJavaCheck check) {
        return Verdicts.offences(List.of(check.findings()), UNBUILT).stream()
            .map(offence -> offence.substring(0, offence.indexOf(' ')))
            .toList();
    }
}
