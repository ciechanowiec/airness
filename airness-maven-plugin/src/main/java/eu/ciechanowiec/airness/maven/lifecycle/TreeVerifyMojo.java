package eu.ciechanowiec.airness.maven.lifecycle;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.maven.AbstractGovernanceMojo;
import eu.ciechanowiec.airness.maven.OncePerSession;
import eu.ciechanowiec.airness.maven.TreeState;
import eu.ciechanowiec.airness.maven.report.ReportProjects;
import java.util.List;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;

/**
 * Reports committable files that changed while a verifying build ran.
 *
 * <p>What this knows is that the tree moved, and not what moved it. A build plugin writing to a
 * tracked file is the usual cause and the one worth refusing, and an author editing the tree while
 * the build ran is the other, so the verdict names both rather than asserting the first. A message
 * that named only the plugins sends whoever reads it to inspect a plugin that did nothing.
 */
@Mojo(name = "tree-verify", defaultPhase = LifecyclePhase.PACKAGE, threadSafe = true)
public final class TreeVerifyMojo extends AbstractGovernanceMojo {

    private static final String MOVED
        = "The working tree content differs from the validate-phase snapshot, so either a build plugin "
            + "wrote to a tracked file or the tree was edited while the build ran";

    @Override
    protected boolean applies() {
        return OncePerSession.firstRun(
            this.session().getRepositorySession().getData(), this.getClass(), this.scope()
        );
    }

    @Override
    protected List<Findings> findings() {
        if (this.formatProfile()) {
            this.getLog().info("The format profile intentionally edits sources; tree comparison is disabled");
            return List.of(new Findings(Closing.HEADLINE, List.of()));
        }
        List<String> changed = TreeState.unchanged(
            this.session().getRepositorySession().getData(), this.repositoryRoot(), this.scope()
        )
            ? List.of() : List.of(MOVED);
        return List.of(new Findings(Closing.HEADLINE, changed));
    }

    private boolean formatProfile() {
        return ReportProjects.formatting(this.session().getRequest());
    }

    private String scope() {
        return TreeState.scope(this.project().getFile().toPath());
    }
}
