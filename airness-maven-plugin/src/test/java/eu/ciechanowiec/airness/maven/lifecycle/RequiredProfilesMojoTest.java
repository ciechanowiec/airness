package eu.ciechanowiec.airness.maven.lifecycle;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.stream.Stream;
import org.apache.maven.model.Model;
import org.apache.maven.model.Profile;
import org.apache.maven.project.MavenProject;
import org.junit.jupiter.api.Test;

class RequiredProfilesMojoTest {

    @Test
    void reportsRequiredActivationAndDeactivationInRequestOrder() {
        assertEquals(
            List.of("missing-active", "missing-inactive"),
            RequiredProfilesMojo.missingProfiles(
                List.of(project("available")), List.of(),
                List.of("missing-active", "missing-active"), List.of("missing-inactive")
            )
        );
    }

    @Test
    void acceptsProfilesFromEveryMavenModelSource() {
        MavenProject child = project("child-profile");
        MavenProject parent = project("parent-profile");
        child.setParent(parent);
        child.setInjectedProfileIds("external", List.of("injected-profile"));
        Profile settings = profile("settings-profile");

        assertEquals(
            List.of(),
            RequiredProfilesMojo.missingProfiles(
                List.of(child), List.of(settings),
                List.of("child-profile", "parent-profile", "injected-profile"),
                List.of("settings-profile")
            )
        );
    }

    @Test
    void acceptsADeclaredProfileThatIsNotActive() {
        assertEquals(
            List.of(),
            RequiredProfilesMojo.missingProfiles(
                List.of(project("format")), List.of(), List.of(), List.of("format")
            )
        );
    }

    @Test
    void delegatesRequiredAndOptionalProfileSemanticsToMavenFour() {
        assertAll(
            () -> assertFalse(RequiredProfilesMojo.nativeValidation("3.9.16")),
            () -> assertFalse(RequiredProfilesMojo.nativeValidation("3.10.0")),
            () -> assertTrue(RequiredProfilesMojo.nativeValidation("4.0.0-rc-6"))
        );
    }

    private static MavenProject project(String... profiles) {
        Model model = new Model();
        List<Profile> declared = Stream.of(profiles)
            .map(RequiredProfilesMojoTest::profile)
            .toList();
        model.setProfiles(declared);
        MavenProject project = new MavenProject(model);
        project.setOriginalModel(model);
        return project;
    }

    @Test
    void deltaRequiresExtendedAndCannotBeUsedForARelease() {
        MavenProject selected = project("delta", "extended", "release");
        selected.setInjectedProfileIds("parent", List.of("delta"));
        assertEquals(
            List.of("Delta is additive to Extended; use mvn verify -Pextended,delta"),
            RequiredProfilesMojo.deltaProblems(List.of(selected))
        );
        selected.setInjectedProfileIds("parent", List.of("delta", "extended"));
        assertTrue(RequiredProfilesMojo.deltaProblems(List.of(selected)).isEmpty());
        selected.setInjectedProfileIds("parent", List.of("delta", "extended", "release"));
        assertEquals(
            List.of("A release requires the complete sweep; remove the delta profile"),
            RequiredProfilesMojo.deltaProblems(List.of(selected))
        );
        assertTrue(RequiredProfilesMojo.deltaProblems(List.of(project("extended"))).isEmpty());
    }

    private static Profile profile(String id) {
        Profile profile = new Profile();
        profile.setId(id);
        return profile;
    }
}
