package eu.ciechanowiec.airness.maven.image;

import eu.ciechanowiec.airness.maven.npm.NpmEvidence;
import java.nio.file.Path;
import org.apache.maven.project.MavenProject;

/**
 * Where the packages of a module's shipped images were listed: by the {@code image} gate of a node project, or by
 * the closing step for the Dockerfiles in the module's own base directory.
 *
 * <p>A node project answers for the language packages of its images through its own vulnerability allowlist,
 * beside its npm packages. A module's own images have no such allowlist. An exception for a runtime they hold is an
 * entry of the module's suppression document, and their other language findings are reported as they stand. That
 * document also holds the exceptions for system packages of both kinds of image.
 *
 * @param module    the module's id
 * @param key       the node project's key, or {@code .} for the module's own base directory
 * @param directory the directory the Dockerfiles are named relative to
 * @param results   the directory the lists and their result file are written to
 * @param node      whether a node project listed the images
 */
public record ImageSource(String module, String key, Path directory, Path results, boolean node) {

    /**
     * The directory, beneath a module's build directory, its own images are listed into.
     */
    public static final String MODULE_RESULTS = "airness-images";

    /**
     * The images the {@code image} gate listed for a node project.
     *
     * @param project the node project
     * @return the source
     */
    public static ImageSource of(NpmEvidence project) {
        return new ImageSource(project.module(), project.key(), project.directory(), project.results(), true);
    }

    /**
     * The images the closing step lists for the Dockerfiles in a module's own base directory.
     *
     * @param project the module
     * @return the source
     */
    public static ImageSource of(MavenProject project) {
        return new ImageSource(
            project.getId(), ".", project.getBasedir().toPath(),
            Path.of(project.getBuild().getDirectory()).resolve(MODULE_RESULTS), false
        );
    }

    /**
     * Names the source for a reader.
     *
     * @return the subject, such as {@code com.example:web:pom:1.0 node project .}
     */
    String subject() {
        return this.module + (this.node ? " node project " + this.key : " module images");
    }
}
