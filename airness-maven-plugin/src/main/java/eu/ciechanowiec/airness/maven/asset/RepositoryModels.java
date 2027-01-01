package eu.ciechanowiec.airness.maven.asset;

import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.apache.maven.project.DefaultProjectBuildingRequest;
import org.apache.maven.project.MavenProject;
import org.apache.maven.project.ProjectBuilder;
import org.apache.maven.project.ProjectBuildingException;
import org.apache.maven.project.ProjectBuildingRequest;
import org.apache.maven.project.ProjectBuildingResult;

/**
 * The models of the project files of a repository, and the files Maven cannot build into one.
 *
 * @param projects the models
 * @param leftOut  the project files without a model
 */
record RepositoryModels(List<MavenProject> projects, List<LeftOutProject> leftOut) {

    RepositoryModels {
        projects = List.copyOf(projects);
        leftOut = List.copyOf(leftOut);
    }

    /**
     * Builds the models without building the modules themselves.
     *
     * @param builder the Maven project builder
     * @param request the session's project building request
     * @param root    the repository root
     * @param poms    every project file of the repository
     * @return the models, and the files left out
     */
    static RepositoryModels read(ProjectBuilder builder, ProjectBuildingRequest request, Path root, List<File> poms) {
        ProjectBuildingRequest models = new DefaultProjectBuildingRequest(request);
        models.setProcessPlugins(false);
        models.setResolveDependencies(false);
        List<ProjectBuildingResult> results = results(builder, poms, models);
        return new RepositoryModels(
            results.stream().filter(RepositoryModels::built).map(ProjectBuildingResult::getProject).toList(),
            results.stream().filter(result -> !built(result)).map(result -> LeftOutProject.of(root, result, poms))
                .toList()
        );
    }

    private static List<ProjectBuildingResult> results(
        ProjectBuilder builder, List<File> poms, ProjectBuildingRequest request
    ) {
        try {
            return builder.build(poms, false, request);
        } catch (ProjectBuildingException exception) {
            // Without a result per project file nothing tells which layers the repository carries, and an empty answer
            // would have the managed files of every layer taken out of it.
            return Objects.requireNonNull(exception.getResults(), "Maven names no project file it could not build");
        }
    }

    private static boolean built(ProjectBuildingResult result) {
        return Optional.ofNullable(result.getProject()).isPresent()
            && result.getProblems().stream().noneMatch(LeftOutProject::fatal);
    }
}
