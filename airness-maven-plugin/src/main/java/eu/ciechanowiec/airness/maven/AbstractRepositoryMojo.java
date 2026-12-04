package eu.ciechanowiec.airness.maven;

/**
 * A goal that reads the repository rather than the module, and therefore runs once however many modules
 * the reactor holds and however many times the lifecycle reaches it.
 *
 * <p>Without the first of those, a five-module build would read the same working tree five times and
 * print the same findings five times. Without the second, a plugin that forks a lifecycle of its own
 * would double them again. The repetition is not merely noise: a reader who has seen a finding four
 * times stops reading the fifth, and the one that differs is the one they miss.
 */
public abstract class AbstractRepositoryMojo extends AbstractGovernanceMojo {

    @Override
    protected final boolean applies() {
        return RepositoryProjects.firstRepositoryRun(
            this.session().getTopLevelProject(), this.project(), this.session().getRepositorySession().getData(),
            this.getClass()
        );
    }
}
