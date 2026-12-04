package eu.ciechanowiec.airness.maven.repository;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.content.EncodingCheck;
import eu.ciechanowiec.airness.maven.AbstractRepositoryMojo;
import java.util.List;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;

/**
 * Every text file the repository carries is UTF-8, so no check that reads text passes one over unread.
 */
@Mojo(name = "encoding", defaultPhase = LifecyclePhase.PACKAGE, threadSafe = true)
public final class EncodingMojo extends AbstractRepositoryMojo {

    @Override
    protected List<Findings> findings() {
        EncodingCheck check = new EncodingCheck(this.repositoryRoot());
        this.getLog().info("Text encoding read " + check.scanned() + " file(s)");
        return check.findings();
    }
}
