package eu.ciechanowiec.airness.maven;

import java.nio.file.Files;
import java.nio.file.Path;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;
import org.apache.maven.model.Model;
import org.apache.maven.project.MavenProject;
import org.jspecify.annotations.Nullable;

/**
 * Builds the Maven projects and the files a test lays out for a goal to read.
 */
@UtilityClass
public final class FixtureProjects {

    private static final String GROUP = "eu.ciechanowiec";

    /**
     * A project of this group whose project file sits in a directory, which is created.
     *
     * @param basedir  the directory of the project
     * @param artifact the artifact id
     * @param parent   the parent project, none for a root
     * @return the project
     */
    @SneakyThrows
    public static MavenProject project(Path basedir, String artifact, @Nullable MavenProject parent) {
        Files.createDirectories(basedir);
        MavenProject project = new MavenProject();
        project.setGroupId(GROUP);
        project.setArtifactId(artifact);
        project.setFile(basedir.resolve("pom.xml").toFile());
        project.setParent(parent);
        return project;
    }

    /**
     * A project of this group known only by its coordinates.
     *
     * @param artifact the artifact id
     * @param version  the version
     * @return the project
     */
    public static MavenProject project(String artifact, String version) {
        Model model = new Model();
        model.setGroupId(GROUP);
        model.setArtifactId(artifact);
        model.setVersion(version);
        return new MavenProject(model);
    }

    /**
     * Writes a file, creating the directories above it.
     *
     * @param file    the file
     * @param content what the file holds
     */
    @SneakyThrows
    public static void write(Path file, String content) {
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }
}
