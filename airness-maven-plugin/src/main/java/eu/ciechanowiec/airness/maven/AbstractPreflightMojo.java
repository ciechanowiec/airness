package eu.ciechanowiec.airness.maven;

import eu.ciechanowiec.airness.governance.Repository;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.project.MavenProject;
import org.jspecify.annotations.Nullable;

/**
 * A goal that runs before the checks do, and asks whether they can mean anything.
 *
 * <p>These deliberately ignore {@code airness.enforce}. That switch withholds a failure about
 * the code, which a project taking the harness on has a reason to want. What it must never withhold is a
 * failure about the harness itself: a source root that names nothing and a clone with no history do not
 * make the checks lenient, they make the checks lie, and a green build is then a statement about a tree
 * nobody read.
 */
public abstract class AbstractPreflightMojo extends AbstractMojo {

    @Parameter(defaultValue = "${project}", readonly = true, required = true)
    private @Nullable MavenProject project;

    @Parameter(defaultValue = "${session}", readonly = true, required = true)
    private @Nullable MavenSession session;

    /**
     * Whether Airness quality and governance checks are bypassed.
     */
    @Parameter(property = "skipTests", defaultValue = "false")
    private boolean skip;

    /**
     * Everything wrong with the way this build is set up, one sentence each.
     *
     * @return the problems, empty when there are none
     */
    protected abstract List<String> problems();

    @Override
    public final void execute() throws MojoFailureException {
        this.decide(this.requiredProblems());
        if (this.skip) {
            this.getLog().info("Skipping Airness because skipTests is true");
        } else if (this.applies()) {
            this.decide(this.problems());
        }
    }

    /**
     * Configuration checks that must run even when tests were explicitly skipped.
     *
     * @return problems that would make the skip itself untrustworthy
     */
    protected List<String> requiredProblems() {
        return List.of();
    }

    /**
     * Whether the check runs for the module being built: in the first module of this repository's build that
     * reaches the goal in the session. A goal that judges something narrower answers for itself.
     *
     * @return whether the check runs
     */
    protected boolean applies() {
        return RepositoryProjects.firstRepositoryRun(
            this.session().getTopLevelProject(), this.project(), this.session().getRepositorySession().getData(),
            this.getClass()
        );
    }

    /**
     * The working tree root, asked of git rather than assumed from the module being built.
     *
     * @return the repository root
     */
    protected final Path repositoryRoot() {
        return Repository.rootFrom(this.project().getBasedir().toPath());
    }

    /**
     * The current project whose harness configuration is being checked.
     *
     * @return the current project
     */
    protected final MavenProject project() {
        return Objects.requireNonNull(this.project, "Maven did not inject the current project");
    }

    /**
     * The Maven session shared by every module in the reactor.
     *
     * @return the active session
     */
    protected final MavenSession session() {
        return Objects.requireNonNull(this.session, "Maven did not inject the current session");
    }

    /**
     * The line Maven closes a refused build with, after each problem was printed on its own.
     *
     * @param count how many problems were printed
     * @return the line, which a goal whose problems are of another kind words for itself
     */
    protected String summary(int count) {
        return count + " problem(s) would leave a later check reporting on nothing";
    }

    private void decide(Collection<String> problems) throws MojoFailureException {
        problems.forEach(problem -> this.getLog().error(problem));
        if (!problems.isEmpty()) {
            throw new MojoFailureException(this.summary(problems.size()));
        }
    }
}
