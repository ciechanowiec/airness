package eu.ciechanowiec.airness.governance.maven;

import static eu.ciechanowiec.airness.governance.maven.VersionReferenceFixtures.LITERAL;
import static eu.ciechanowiec.airness.governance.maven.VersionReferenceFixtures.VERSION;
import static eu.ciechanowiec.airness.governance.maven.VersionReferenceFixtures.build;
import static eu.ciechanowiec.airness.governance.maven.VersionReferenceFixtures.dependencies;
import static eu.ciechanowiec.airness.governance.maven.VersionReferenceFixtures.problems;
import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.governance.Xml;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class VersionReferencesTest {

    @Test
    void refusesALiteralDependencyVersion() {
        assertEquals(List.of(LITERAL), problems(dependencies(VERSION)));
    }

    @Test
    void acceptsADeclaredVersionProperty() {
        assertEquals(List.of(), problems(dependencies("${text.version}")));
    }

    @Test
    void acceptsTheProjectVersion() {
        assertEquals(List.of(), problems(dependencies("${project.version}")));
    }

    @Test
    void acceptsAVersionPropertyWrittenWithSurroundingWhitespace() {
        assertEquals(List.of(), problems(dependencies("\n    ${text.version}\n")));
    }

    @Test
    void refusesTextAroundAVersionProperty() {
        assertEquals(1, problems(dependencies("${text.version}-jre")).size());
    }

    @Test
    void refusesTwoPropertiesInOneVersion() {
        assertEquals(1, problems(dependencies("${text.version}${text.version}")).size());
    }

    @Test
    void refusesAPropertyWhoseNameDoesNotEndInVersion() {
        assertEquals(1, problems(dependencies("${text}"), "text").size());
    }

    @Test
    void refusesAProjectModelExpressionOtherThanTheProjectVersion() {
        assertEquals(1, problems(dependencies("${project.parent.version}")).size());
    }

    @Test
    void refusesAnUndeclaredVersionProperty() {
        assertEquals(
            List.of(
                "Declare tomcat.version in this project's properties for org.apache.commons:commons-text"
                    + "; ${tomcat.version} is declared by no pom of the project, so it resolves to no version the "
                    + "project chose"
            ),
            problems(dependencies("${tomcat.version}"))
        );
    }

    // The harness's root pom versions its own build under this namespace, which a project may not declare.
    @Test
    void refusesAVersionPropertyUnderTheAirnessNamespace() {
        assertEquals(
            List.of(
                "Version org.apache.commons:commons-text from a property of the project's own"
                    + "; Airness owns ${airness.plugin.lang3.version}"
            ),
            problems(dependencies("${airness.plugin.lang3.version}"))
        );
    }

    // Declaring the name is refused by ManagedVersions, so the repair this rule names is a name of the project's own.
    @Test
    void refusesAnUndeclaredVersionPropertyAirnessOwns() {
        assertEquals(
            List.of(
                "Version org.apache.commons:commons-text from a property of the project's own"
                    + "; Airness owns ${pmd.version}"
            ),
            problems(dependencies("${pmd.version}"))
        );
    }

    @Test
    void leavesADeclaredVersionPropertyAirnessOwnsToTheRuleRefusingTheDeclaration() {
        assertEquals(List.of(), problems(dependencies("${pmd.version}"), "pmd.version"));
    }

    @Test
    void ignoresTheProjectAndParentVersions() {
        String pom = """
            <project>
                <parent><groupId>org.example</groupId><artifactId>company</artifactId><version>1</version></parent>
                <version>1.0.0</version>
            </project>
            """;
        assertEquals(List.of(), VersionReferences.problems(Xml.parse(pom).getDocumentElement(), Set.of()).toList());
    }

    @Test
    void ignoresAnUnversionedDeclaration() {
        assertEquals(
            List.of(),
            problems("<dependencies><dependency><artifactId>commons-text</artifactId></dependency></dependencies>")
        );
    }

    // ManagedVersions already refuses a version the project writes for a coordinate Airness owns.
    @Test
    void passesOverACoordinateAirnessManages() {
        String plugin = "<plugins><plugin><artifactId>maven-dependency-plugin</artifactId><version>3.11.0</version>"
            + "</plugin></plugins>";
        assertEquals(List.of(), problems(build(plugin)));
    }

    @Test
    void reportsOnceForTwoIdenticalDeclarations() {
        assertEquals(
            List.of(LITERAL),
            problems(
                dependencies(VERSION) + "<dependencyManagement>" + dependencies(VERSION)
                    + "</dependencyManagement>"
            )
        );
    }
}
