package eu.ciechanowiec.airness.governance.maven;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DocumentLintTest {

    private static final String PINNED = "1.2.0";

    private static final String LEFT_OUT = """
        <project>%s<build><plugins><plugin>
            <groupId>eu.ciechanowiec</groupId>
            <artifactId>adocent-maven-plugin</artifactId>
            <executions><execution><id>airness-documents</id><phase>none</phase></execution></executions>
        </plugin></plugins></build></project>
        """;

    @TempDir
    private Path directory;

    @Test
    void acceptsThePinnedVersionAndEveryLaterOne() {
        for (String version : List.of("1.2.0", "1.2.1", "1.10.0", "2.0.0")) {
            assertEquals(List.of(), DocumentLint.problems(this.declaring(version), PINNED, false), version);
        }
    }

    @Test
    void refusesAnEarlierVersionAndOneThatIsNotExact() {
        for (
            String version : List.of(
                "1.1.9", "1.2.0-SNAPSHOT", "1.2.0-rc1", "1.2.0-20260101.010101-1", "1.3.0-preview", "[1.2.0,)",
                "LATEST", "${other.version}", ""
            )
        ) {
            assertEquals(
                List.of(
                    "Set adocent-maven-plugin.version to an exact version of at least 1.2.0 instead of " + version
                ),
                DocumentLint.problems(this.declaring(version), PINNED, true)
            );
        }
    }

    @Test
    void acceptsALaterSnapshotOnlyInAnUnreleasedProject() {
        Path pom = this.declaring("1.3.0-SNAPSHOT");
        assertAll(
            () -> assertEquals(List.of(), DocumentLint.problems(pom, PINNED, true)),
            () -> assertEquals(
                List.of(
                    "Set adocent-maven-plugin.version to an exact version of at least 1.2.0 instead of "
                        + "1.3.0-SNAPSHOT; a released project takes no SNAPSHOT"
                ),
                DocumentLint.problems(pom, PINNED, false)
            )
        );
    }

    @Test
    void readsAProfileThatIsNotActive() {
        Path pom = this.written(
            "<project><profiles><profile><properties><adocent-maven-plugin.version>1</adocent-maven-plugin.version>"
                + "</properties></profile></profiles></project>"
        );
        assertEquals(1, DocumentLint.problems(pom, PINNED, true).size());
    }

    // The parent's management reads the property, so nothing in the project's own pom has to.
    @Test
    void leavesTheVersionToTheProjectInEveryOtherRule() {
        Path pom = this.declaring("2.0.0");
        assertAll(
            () -> assertEquals(List.of(), ManagedVersions.problems(pom)),
            () -> assertEquals(List.of(), MavenModelPolicy.problems(pom))
        );
    }

    @Test
    void letsAProjectBindThePluginToItsOwnDocuments() {
        Path pom = this.written(
            """
                <project><build><plugins><plugin>
                    <groupId>eu.ciechanowiec</groupId>
                    <artifactId>adocent-maven-plugin</artifactId>
                    <executions><execution>
                        <id>manual</id>
                        <goals><goal>lint</goal><goal>convert</goal></goals>
                        <configuration><documents><document>docs/manual.adoc</document></documents></configuration>
                    </execution></executions>
                </plugin></plugins></build></project>
                """
        );
        assertAll(
            () -> assertEquals(List.of(), ManagedVersions.problems(pom)),
            () -> assertEquals(List.of(), MavenModelPolicy.problems(pom))
        );
    }

    @Test
    void namesThePropertyThatRaisesAVersionWrittenOnThePlugin() {
        Path pom = this.written(
            """
                <project><build><plugins><plugin>
                    <groupId>eu.ciechanowiec</groupId>
                    <artifactId>adocent-maven-plugin</artifactId>
                    <version>2.0.0</version>
                </plugin></plugins></build></project>
                """
        );
        assertEquals(
            List.of(
                "Remove child <version> from eu.ciechanowiec:adocent-maven-plugin; raise it with the property "
                    + "adocent-maven-plugin.version"
            ),
            ManagedVersions.problems(pom)
        );
    }

    @Test
    void letsOnlyAdocentItselfLeaveTheInheritedLintOut() {
        String refusal = "Remove child execution airness-documents; Airness owns every airness-* execution";
        String own = "<groupId>eu.ciechanowiec</groupId><artifactId>adocent-reactor</artifactId>";
        String inherited = "<parent><groupId>eu.ciechanowiec</groupId></parent>"
            + "<artifactId>adocent-reactor</artifactId>";
        String stranger = "<groupId>org.sample</groupId><artifactId>adocent-reactor</artifactId>";
        String neighbour = "<groupId>eu.ciechanowiec</groupId><artifactId>other</artifactId>";
        assertAll(
            () -> assertEquals(List.of(), MavenModelPolicy.problems(this.written(LEFT_OUT.formatted(own)))),
            () -> assertEquals(
                List.of(refusal), MavenModelPolicy.problems(this.written(LEFT_OUT.formatted(inherited)))
            ),
            () -> assertEquals(List.of(refusal), MavenModelPolicy.problems(this.written(LEFT_OUT.formatted(stranger)))),
            () -> assertEquals(List.of(refusal), MavenModelPolicy.problems(this.written(LEFT_OUT.formatted(neighbour))))
        );
    }

    // Maven fills the property in before it merges the execution into the inherited one of that id.
    @Test
    void refusesAnExecutionWhoseIdAPropertyCompletes() {
        Path pom = this.written(LEFT_OUT.formatted("").replace("airness-documents", "${prefix}documents"));
        assertEquals(
            List.of(
                "Write the id of child execution ${prefix}documents without a property; it can name an inherited one"
            ),
            MavenModelPolicy.problems(pom)
        );
    }

    private Path declaring(String version) {
        return this.written(
            "<project><properties><adocent-maven-plugin.version>" + version
                + "</adocent-maven-plugin.version></properties></project>"
        );
    }

    @SneakyThrows
    private Path written(String pom) {
        return Files.writeString(this.directory.resolve("pom.xml"), pom);
    }
}
