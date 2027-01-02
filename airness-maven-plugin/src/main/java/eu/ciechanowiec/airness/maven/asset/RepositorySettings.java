package eu.ciechanowiec.airness.maven.asset;

import eu.ciechanowiec.airness.governance.Repository;
import eu.ciechanowiec.airness.maven.CommaList;
import eu.ciechanowiec.airness.maven.RepositoryProjects;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import org.apache.maven.project.MavenProject;
import org.apache.maven.project.ProjectBuilder;
import org.apache.maven.project.ProjectBuildingRequest;
import org.jspecify.annotations.Nullable;

/**
 * The settings a goal reads the whole repository by, which are those of the root project whichever module the build
 * started in.
 *
 * <p>A build of one module, as {@code -pl} selects it, makes that module the top-level project, so the goals that
 * read the repository run there and Maven fills their parameters from that module's properties. A module that inherits
 * an Airness parent directly inherits nothing from the root pom, and such a build would judge the files of the root
 * without the exclusions the root declares for them. The root's settings are therefore read from its own project file,
 * which also gives a build started inside the module's directory the verdict of the full build.
 */
public final class RepositorySettings {

    /**
     * The property naming further files a generator owns.
     */
    public static final String GENERATED = "airness.generated.files";

    /**
     * The property naming the managed files the project has taken over from the harness.
     */
    public static final String UNMANAGED = "airness.assets.unmanaged";

    private final Path root;
    private final List<MavenProject> modules;
    private final Optional<Properties> governing;

    private RepositorySettings(Path root, List<MavenProject> modules, Optional<Properties> governing) {
        this.root = root;
        this.modules = List.copyOf(modules);
        this.governing = governing;
    }

    /**
     * Finds the settings that govern the repository.
     *
     * <p>They are the root project's when the module being built is not that project and the root inherits an Airness
     * parent, as the full build requires of it. A repository without such a root has no full build to agree with, so
     * there the module's own settings stand. What the invocation sets with {@code -D} wins over every project file, as
     * Maven itself decides it. The root is read together with every other project file, because it may import a bill of
     * materials one of its own modules builds.
     *
     * @param builder the Maven project builder
     * @param request the session's project building request
     * @param current the module being built
     * @param root    the repository root
     * @return the settings
     * @throws IllegalStateException when Maven cannot build a root project that may govern the repository
     */
    public static RepositorySettings of(
        ProjectBuilder builder, ProjectBuildingRequest request, MavenProject current, Path root
    ) {
        RepositoryModels models = RepositoryModels.read(builder, request, root, RepositorySites.projectFiles(root));
        if (at(root, current)) {
            return new RepositorySettings(root, models.projects(), Optional.empty());
        }
        models.leftOut().stream().filter(LeftOutProject::mayCarryLayer)
            .filter(unread -> Path.of(RepositorySites.POM).equals(unread.file()))
            .forEach(RepositorySettings::refuse);
        Optional<Properties> governing = models.projects().stream().filter(project -> at(root, project))
            .filter(RepositoryProjects::ownsRepositoryChecks).findFirst()
            .map(project -> merged(project.getProperties(), request));
        return new RepositorySettings(root, models.projects(), governing);
    }

    /**
     * The entries of a comma-separated setting.
     *
     * @param property the setting's property
     * @param own      the value Maven resolved for the module being built
     * @return the root project's entries where it governs the repository, else the module's own
     */
    public List<String> entries(String property, @Nullable String own) {
        return CommaList.entries(this.governing.map(settings -> settings.getProperty(property, "")).orElse(own));
    }

    /**
     * Every file a generator owns, as {@link OwnedFiles#generated} gathers them, with those the settings declare.
     *
     * @param own the value of {@link #GENERATED} Maven resolved for the module being built
     * @return repository-relative paths and globs
     */
    public List<String> generatedFiles(@Nullable String own) {
        return OwnedFiles.generated(
            this.root, RepositorySites.of(this.root, this.modules), this.entries(GENERATED, own)
        );
    }

    private static boolean at(Path root, MavenProject project) {
        return Repository.real(project.getBasedir().toPath()).equals(Repository.real(root));
    }

    // The module's own settings would stand in for those of the root without a word.
    private static void refuse(LeftOutProject unread) {
        throw new IllegalStateException(
            "Maven cannot build the model of the root " + unread.file() + ", whose settings govern the checks of the"
                + " repository: " + unread.reason()
        );
    }

    private static Properties merged(Properties declared, ProjectBuildingRequest request) {
        Properties merged = new Properties();
        merged.putAll(declared);
        merged.putAll(request.getSystemProperties());
        merged.putAll(request.getUserProperties());
        return merged;
    }
}
