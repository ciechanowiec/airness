package eu.ciechanowiec.airness.maven.image;

import com.fasterxml.jackson.databind.ObjectMapper;
import eu.ciechanowiec.airness.governance.Repository;
import eu.ciechanowiec.airness.maven.RepositoryProjects;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.project.MavenProject;
import org.jspecify.annotations.Nullable;

/**
 * Builds the dev container image this repository names and writes the list of its packages, which the Extended
 * verification of this repository alone looks up, as {@link DevContainer} describes.
 *
 * <p>The image is built by the repository's own {@code .devcontainer/build.sh}, as the dev container tools build it,
 * and listed by the pinned scanner as a shipped image is. The list names the image it was made from, and a test of
 * this repository holds it to the image the dev container configuration names, so it is made again whenever the
 * image changes. This runs in the Airness repository alone.
 */
@Mojo(name = "devcontainer-inventory", aggregator = true, threadSafe = true)
public final class DevcontainerInventoryMojo extends AbstractMojo {

    private static final String LIST = "airness-assets/src/main/resources/" + DevContainer.RESOURCE;

    @Parameter(defaultValue = "${session}", readonly = true, required = true)
    private @Nullable MavenSession session;

    @Override
    public void execute() throws MojoExecutionException, MojoFailureException {
        MavenProject top = Objects.requireNonNull(this.session, "Maven did not inject the session")
            .getTopLevelProject();
        if (!RepositoryProjects.selfRepository(top)) {
            throw new MojoFailureException(
                "The dev container belongs to Airness, which lists its packages for its own Extended verification;"
                    + " list it in the Airness repository"
            );
        }
        Path root = Repository.rootFrom(top.getBasedir().toPath());
        String image = image(root);
        this.getLog().info("Building " + image + " with .devcontainer/build.sh");
        build(root);
        this.getLog().info("Listing the packages of " + image);
        Path list = root.resolve(LIST);
        try {
            Files.createDirectories(Objects.requireNonNull(list.getParent()));
            Files.writeString(list, DevContainer.listed(image, DockerImages.system().packages(image)));
        } catch (IOException exception) {
            throw new MojoExecutionException("Could not write " + list, exception);
        }
        this.getLog().info("Wrote " + LIST + "; install airness-assets so the plugin reads it");
    }

    private static String image(Path root) throws MojoExecutionException {
        try {
            return new ObjectMapper().readTree(root.resolve(DevContainer.CONFIGURATION).toFile()).path("image")
                .asText();
        } catch (IOException exception) {
            throw new MojoExecutionException("Could not read " + DevContainer.CONFIGURATION, exception);
        }
    }

    private static void build(Path root) throws MojoExecutionException {
        try {
            int code = new ProcessBuilder("sh", ".devcontainer/build.sh").directory(root.toFile()).inheritIO().start()
                .waitFor();
            if (code != 0) {
                throw new MojoExecutionException(".devcontainer/build.sh failed with exit code " + code);
            }
        } catch (IOException exception) {
            throw new MojoExecutionException("Could not start .devcontainer/build.sh", exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new MojoExecutionException("Interrupted while building the dev container", exception);
        }
    }
}
