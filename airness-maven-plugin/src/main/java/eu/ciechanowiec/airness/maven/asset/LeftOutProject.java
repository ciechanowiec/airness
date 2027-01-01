package eu.ciechanowiec.airness.maven.asset;

import eu.ciechanowiec.airness.maven.AirnessCoordinates;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.apache.maven.model.Model;
import org.apache.maven.model.Parent;
import org.apache.maven.model.building.ModelProblem;
import org.apache.maven.model.io.xpp3.MavenXpp3Reader;
import org.apache.maven.project.ProjectBuildingResult;
import org.codehaus.plexus.util.xml.pull.XmlPullParserException;

/**
 * A project file of the repository that Maven cannot build into a model, so the managed files follow no layer of it.
 *
 * @param file          the file, relative to the repository root
 * @param reason        why Maven cannot build it
 * @param mayCarryLayer whether it may be a module of this repository that carries a layer, as one that inherits an
 *                      Airness parent, directly or through another project of the repository, and one nobody can read
 */
record LeftOutProject(Path file, String reason, boolean mayCarryLayer) {

    /**
     * Describes a project file the read left out.
     *
     * @param root       the repository root
     * @param result     what Maven made of the file
     * @param repository every project file of the repository
     * @return the description
     */
    static LeftOutProject of(Path root, ProjectBuildingResult result, Collection<File> repository) {
        Path pom = result.getPomFile().toPath();
        String reason = result.getProblems().stream().filter(LeftOutProject::fatal).map(ModelProblem::getMessage)
            .findFirst().orElse("it gives no project");
        boolean mayCarryLayer = model(pom).map(
            read -> Optional.ofNullable(read.getParent()).filter(parent -> governed(parent, repository)).isPresent()
        ).orElse(true);
        return new LeftOutProject(root.relativize(pom), reason, mayCarryLayer);
    }

    /**
     * Whether a problem of a model keeps Maven from building it.
     *
     * @param problem the problem
     * @return whether it is more than a warning
     */
    static boolean fatal(ModelProblem problem) {
        return problem.getSeverity() != ModelProblem.Severity.WARNING;
    }

    /**
     * Says which file was left out, and why.
     *
     * @return the sentence
     */
    String description() {
        return "Left out " + this.file + ", so the managed files follow no layer of it, because Maven cannot build its"
            + " model: " + this.reason;
    }

    private static boolean governed(Parent parent, Collection<File> repository) {
        Set<String> projects = repository.stream().flatMap(pom -> model(pom.toPath()).stream())
            .map(Model::getArtifactId).collect(Collectors.toSet());
        return AirnessCoordinates.GROUP.equals(parent.getGroupId()) || projects.contains(parent.getArtifactId());
    }

    private static Optional<Model> model(Path pom) {
        try (InputStream content = Files.newInputStream(pom)) {
            return Optional.of(new MavenXpp3Reader().read(content, false));
        } catch (IOException | XmlPullParserException _) {
            // A file nobody can read, such as one that holds merge conflict markers, names no parent.
            return Optional.empty();
        }
    }
}
