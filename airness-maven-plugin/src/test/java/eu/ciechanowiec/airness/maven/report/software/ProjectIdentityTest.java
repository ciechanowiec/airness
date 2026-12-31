package eu.ciechanowiec.airness.maven.report.software;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.governance.software.SoftwareProject;
import java.util.List;
import java.util.stream.Stream;
import org.apache.maven.model.Developer;
import org.apache.maven.model.Organization;
import org.apache.maven.project.MavenProject;
import org.junit.jupiter.api.Test;

class ProjectIdentityTest {

    @Test
    void readsWhatTheProjectFileStates() {
        MavenProject project = project();
        project.setName("Harbor Desk");
        project.setDescription(" Plans harbors. ");
        project.setDevelopers(Stream.of("Ada", " ", "Bo").map(ProjectIdentityTest::developer).toList());
        assertEquals(
            new SoftwareProject("Harbor Desk", "Plans harbors.", "1.0", "Ada, Bo", "Ada@example.org"),
            ProjectIdentity.of(project)
        );
        Organization organization = new Organization();
        organization.setName("Sample GmbH");
        project.setOrganization(organization);
        assertEquals("Sample GmbH", ProjectIdentity.of(project).owner());
    }

    @Test
    void fallsBackToTheCoordinatesOfAProjectThatStatesNothing() {
        assertEquals(
            new SoftwareProject("shop", "shop", "1.0", "org.sample", "none@example.org"), ProjectIdentity.of(project())
        );
    }

    private static MavenProject project() {
        MavenProject project = new MavenProject();
        project.setGroupId("org.sample");
        project.setArtifactId("shop");
        project.setVersion("1.0");
        project.setDevelopers(List.of());
        return project;
    }

    private static Developer developer(String name) {
        Developer developer = new Developer();
        developer.setName(name);
        developer.setEmail(name + "@example.org");
        return developer;
    }
}
