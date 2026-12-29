package eu.ciechanowiec.airness.maven.lifecycle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import eu.ciechanowiec.airness.governance.container.DeclaredContainerImage;
import java.util.List;
import org.apache.maven.project.MavenProject;
import org.junit.jupiter.api.Test;

/**
 * Image discovery reads the effective Maven properties and keeps the property beside its reference for
 * actionable update output.
 */
class VersionImagesTest {

    @Test
    void readsEveryAirnessOwnedImageProperty() {
        MavenProject project = new MavenProject();
        project.getProperties().setProperty("gitleaks.image", "example/gitleaks:1.2@sha256:digest");
        project.getProperties().setProperty("shellcheck.image", "example/shellcheck:3.4@sha256:digest");
        project.getProperties().setProperty("checkov.image", "example/checkov:4.5@sha256:digest");
        project.getProperties().setProperty("hadolint.image", "example/hadolint:5.6@sha256:digest");
        project.getProperties().setProperty("actionlint.image", "example/actionlint:6.7@sha256:digest");
        project.getProperties().setProperty("opentofu.image", "ghcr.io/example/opentofu:8.9@sha256:digest");
        project.getProperties().setProperty("trivy.image", "example/trivy:7.8@sha256:digest");
        project.getProperties().setProperty("nuclei.image", "example/nuclei:8.1@sha256:digest");
        project.getProperties().setProperty("zizmor.image", "ghcr.io/example/zizmor:9.1@sha256:digest");

        assertEquals(
            List.of(
                new DeclaredContainerImage("gitleaks.image", "example/gitleaks:1.2@sha256:digest"),
                new DeclaredContainerImage("shellcheck.image", "example/shellcheck:3.4@sha256:digest"),
                new DeclaredContainerImage("checkov.image", "example/checkov:4.5@sha256:digest"),
                new DeclaredContainerImage("hadolint.image", "example/hadolint:5.6@sha256:digest"),
                new DeclaredContainerImage("actionlint.image", "example/actionlint:6.7@sha256:digest"),
                new DeclaredContainerImage("opentofu.image", "ghcr.io/example/opentofu:8.9@sha256:digest"),
                new DeclaredContainerImage("trivy.image", "example/trivy:7.8@sha256:digest"),
                new DeclaredContainerImage("nuclei.image", "example/nuclei:8.1@sha256:digest"),
                new DeclaredContainerImage("zizmor.image", "ghcr.io/example/zizmor:9.1@sha256:digest")
            ),
            VersionImages.from(project)
        );
    }

    @Test
    void rejectsAMissingOwnedImageProperty() {
        MavenProject project = new MavenProject();
        project.getProperties().setProperty("gitleaks.image", "example/gitleaks:1.2@sha256:digest");

        assertThrows(IllegalStateException.class, () -> VersionImages.from(project));
    }
}
