package eu.ciechanowiec.airness.governance.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.ProjectFiles;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The ways a project file can switch a verdict off without saying so.
 *
 * <p>A separate class from {@link MavenModelPolicyTest} because that one is at the method ceiling the rule set sets,
 * which is the same reason {@link ProjectFiles} stands apart from
 * {@link eu.ciechanowiec.airness.governance.self.SelfHarnessMirrorTest}.
 *
 * <p>Each case here reported nothing before the rule it exercises existed. That is what makes them
 * worth pinning: a check that fails loudly gets fixed, while one that passes quietly is believed.
 */
class MavenModelBypassTest {

    @TempDir
    private Path directory;

    @Test
    void rejectsARepointedCoverageReport() {
        String pom = """
            <project>
                <properties><jacoco.reportFile>nowhere/jacoco.xml</jacoco.reportFile></properties>
            </project>
            """;
        assertEquals(
            List.of("Remove child property jacoco.reportFile; it can bypass the Airness verdict"),
            this.problems(pom),
            "a report path aimed at nothing leaves every coverage exclusion unexamined and reading clean"
        );
    }

    @Test
    void rejectsACommittedTestSelection() {
        assertEquals(
            List.of("Remove child property test; it can bypass the Airness verdict"),
            this.problems(
                "<project><profiles><profile><properties><test>SmokeTest</test>"
                    + "</properties></profile></profiles></project>"
            )
        );
    }

    @Test
    void rejectsMovingTheDefaultTestExecution() {
        assertTrue(
            this.problems(
                surefire(
                    "<executions><execution><id>default-test</id><phase>none</phase>"
                        + "</execution></executions>"
                )
            ).stream().anyMatch(problem -> problem.contains("phase"))
        );
    }

    @Test
    void acceptsAnAdditionalFailsafeExecution() {
        assertTrue(
            this.problems(
                surefire(
                    "<executions><execution><id>default-integration-test</id><phase>none</phase>"
                        + "</execution></executions>"
                ).replace("maven-surefire-plugin", "maven-failsafe-plugin")
            ).isEmpty()
        );
    }

    @Test
    void leavesAnUnrelatedPluginPhaseAlone() {
        assertTrue(
            this.problems(
                surefire(
                    "<executions><execution><id>default-compile</id><phase>compile</phase>"
                        + "</execution></executions>"
                ).replace("maven-surefire-plugin", "maven-compiler-plugin")
            ).isEmpty()
        );
    }

    @Test
    void acceptsRestatingTheDefaultTestPhase() {
        assertTrue(
            this.problems(
                surefire(
                    "<executions><execution><id>default-test</id><phase>test</phase>"
                        + "</execution></executions>"
                )
            ).isEmpty()
        );
    }

    @Test
    void rejectsATestBypassInsideALifecycleExecution() {
        String pom = surefire(
            """
                <executions><execution>
                    <id>default-test</id>
                    <configuration><skip>true</skip></configuration>
                </execution></executions>
                """
        );
        assertTrue(
            this.problems(pom).stream().anyMatch(problem -> problem.contains("skip")),
            "Maven merges executions by id, so a default-* execution edits the inherited run rather than adding one"
        );
    }

    @Test
    void acceptsAnExecutionTheProjectAddsUnderANameOfItsOwn() {
        String pom = surefire(
            """
                <executions><execution>
                    <id>project-smoke-tests</id>
                    <configuration><skip>true</skip></configuration>
                </execution></executions>
                """
        );
        assertTrue(
            this.problems(pom).isEmpty(),
            "an execution bound beside the inherited one adds work rather than replacing what the harness bound"
        );
    }

    @Test
    void readsAPropertyBlockThatNamesOneNameTwice() {
        String pom = """
            <project>
                <properties><a.version>1</a.version><a.version>2</a.version></properties>
                <use>${a.version}</use>
            </project>
            """;
        assertTrue(
            this.problems(pom).isEmpty(),
            "a repeated name is well-formed XML that Maven accepts, so reading it must not end every model rule"
        );
    }

    // Both cases above are about the test runner, so the artifact is named here rather than passed in
    // at each call with the one value it ever takes.
    private static String surefire(String body) {
        return """
            <project><build><plugins><plugin>
                <artifactId>maven-surefire-plugin</artifactId>%s
            </plugin></plugins></build></project>
            """.formatted(body);
    }

    @SneakyThrows
    private List<String> problems(CharSequence pom) {
        Path path = Files.writeString(this.directory.resolve("pom.xml"), pom);
        return MavenModelPolicy.problems(path);
    }
}
