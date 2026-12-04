package eu.ciechanowiec.airness.maven.repository;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.asset.EntryFileCheck;
import eu.ciechanowiec.airness.maven.AbstractRepositoryMojo;
import java.util.List;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;

/**
 * {@code AGENTS.md} holds instructions, and no {@code CLAUDE.md} exists anywhere in the working tree. Its
 * managed blocks are checked by {@code assets-check} with the other managed files.
 */
@Mojo(name = "entry-files", defaultPhase = LifecyclePhase.PACKAGE, threadSafe = true)
public final class EntryFilesMojo extends AbstractRepositoryMojo {

    @Override
    protected List<Findings> findings() {
        return new EntryFileCheck(this.repositoryRoot()).findings();
    }
}
