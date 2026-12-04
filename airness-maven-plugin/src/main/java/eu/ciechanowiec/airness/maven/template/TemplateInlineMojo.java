package eu.ciechanowiec.airness.maven.template;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.template.TemplateInlineCheck;
import eu.ciechanowiec.airness.maven.AbstractGovernanceMojo;
import java.util.List;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;

/**
 * A module's markup carries no script, event handler, {@code javascript:} address or stylesheet written
 * inline, where no frontend source check reads it.
 *
 * <p>This runs per module rather than once for the repository, for the same reason template-parse
 * does: the resources it reads are the module's own, and a module that declares no resource directory
 * is passed over.
 */
@Mojo(name = "template-inline", defaultPhase = LifecyclePhase.PACKAGE, threadSafe = true)
public final class TemplateInlineMojo extends AbstractGovernanceMojo {

    @Override
    protected boolean applies() {
        return !this.moduleResourceRoots().isEmpty();
    }

    @Override
    protected List<Findings> findings() {
        TemplateInlineCheck check = new TemplateInlineCheck(
            this.repositoryRoot(), this.moduleResourceRoots()
        );
        this.getLog().info("Template inline code read " + check.scanned() + " markup resource(s)");
        return check.findings();
    }
}
