package eu.ciechanowiec.airness.maven.repository;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.PublisherAnswers;
import eu.ciechanowiec.airness.governance.action.ActionFreshnessCheck;
import eu.ciechanowiec.airness.governance.action.GitHubReleases;
import eu.ciechanowiec.airness.maven.AbstractRepositoryMojo;
import eu.ciechanowiec.airness.maven.RepositoryProjects;
import java.nio.file.Path;
import java.util.List;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;

/**
 * Every action a GitHub Actions workflow or composite action uses is pinned to the commit of the release its comment
 * names, and no newer release has been out longer than the action freshness bound allows.
 *
 * <p>A newer release is a warning from the day after it came out until the bound fails the pin. The last answer of
 * GitHub is kept, as {@link PublisherAnswers} describes, and stands in with a warning while GitHub cannot be read.
 *
 * <p>The build of Airness itself holds its own workflows, and the ones it hands to projects, to a shorter bound.
 */
@Mojo(name = "action-freshness", defaultPhase = LifecyclePhase.PACKAGE, threadSafe = true)
public final class ActionFreshnessMojo extends AbstractRepositoryMojo {

    private static final String INDENT = "  ";

    @Override
    protected List<Findings> findings() {
        PublisherAnswers answers = PublisherAnswers.inHome();
        GitHubReleases releases = GitHubReleases.published(answers);
        Path root = this.repositoryRoot();
        ActionFreshnessCheck check = RepositoryProjects.selfTree(this.project(), root)
            ? ActionFreshnessCheck.self(root, releases) : ActionFreshnessCheck.governed(root, releases);
        this.getLog().info("Action freshness read " + check.scanned() + " CI file(s)");
        this.warn("The following newer releases of actions are available:", check.updates());
        this.warn("The freshness of the following actions cannot be judged:", check.unjudged());
        List<Findings> findings = check.findings();
        answers.standIns().forEach(this.getLog()::warn);
        return findings;
    }

    private void warn(String heading, List<String> lines) {
        if (!lines.isEmpty()) {
            this.getLog().warn(heading);
            lines.forEach(line -> this.getLog().warn(INDENT + line));
        }
    }
}
