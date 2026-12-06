package eu.ciechanowiec.airness.governance.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.governance.Xml;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

class PinnedArtifactsTest {

    @Test
    void readsTheBuildExtensionsOfTheProjectAndItsProfiles() {
        String pom = """
            <project>
                <build><extensions><extension><artifactId>project</artifactId></extension></extensions></build>
                <profiles><profile><id>p</id>
                    <build><extensions><extension><artifactId>profile</artifactId></extension></extensions></build>
                </profile></profiles>
                <reporting><extensions><extension><artifactId>reporting</artifactId></extension></extensions>
                </reporting>
                <build><plugins><plugin><artifactId>a</artifactId><configuration>
                    <extension><artifactId>loose</artifactId></extension>
                    <build><extensions><extension><artifactId>nested</artifactId></extension></extensions></build>
                </configuration></plugin></plugins></build>
            </project>
            """;
        assertEquals(List.of("project", "profile"), artifacts(PinnedArtifacts.extensions(root(pom))));
    }

    @Test
    void readsTheArtifactItemsOfADeclaredPluginAndItsExecutions() {
        String pom = """
            <project><build><plugins><plugin>
                <artifactId>maven-dependency-plugin</artifactId>
                <configuration><artifactItems><artifactItem><artifactId>plugin</artifactId></artifactItem>
                </artifactItems></configuration>
                <executions><execution><id>copy</id>
                    <configuration><artifactItems><artifactItem><artifactId>execution</artifactId></artifactItem>
                    </artifactItems></configuration>
                </execution></executions>
                <artifactItems><artifactItem><artifactId>unconfigured</artifactId></artifactItem></artifactItems>
                <other><configuration><artifactItems><artifactItem><artifactId>other</artifactId></artifactItem>
                </artifactItems></configuration></other>
                <goals><execution><configuration><artifactItems><artifactItem><artifactId>stray</artifactId>
                </artifactItem></artifactItems></configuration></execution></goals>
                <configuration><plugin><configuration><artifactItems><artifactItem><artifactId>nested</artifactId>
                </artifactItem></artifactItems></configuration></plugin></configuration>
            </plugin></plugins></build>
            <executions><execution><configuration><artifactItems><artifactItem><artifactId>orphan</artifactId>
            </artifactItem></artifactItems></configuration></execution></executions>
            </project>
            """;
        assertEquals(List.of("plugin", "execution"), artifacts(PinnedArtifacts.artifactItems(root(pom))));
    }

    private static Element root(String pom) {
        return Xml.parse(pom).getDocumentElement();
    }

    private static List<String> artifacts(Stream<Node> declarations) {
        return declarations.map(node -> Xml.text(node, "artifactId").orElseThrow()).toList();
    }
}
