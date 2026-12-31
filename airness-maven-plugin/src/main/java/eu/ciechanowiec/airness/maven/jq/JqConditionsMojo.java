package eu.ciechanowiec.airness.maven.jq;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.maven.AbstractRepositoryMojo;
import java.util.List;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;

/**
 * Every condition and every listed value of a jq module is covered: a test fails once an operand of {@code and} or
 * {@code or}, a value of a list or a branch of an {@code if} is taken out of a copy of the module.
 *
 * <p>The {@code jq} goal, which runs in every build, asks only whether a test covers each function. This one runs every
 * test again for each part it takes out, so it belongs to Extended verification.
 */
@Mojo(name = "jq-conditions", defaultPhase = LifecyclePhase.PREPARE_PACKAGE, threadSafe = true)
public final class JqConditionsMojo extends AbstractRepositoryMojo {

    @Override
    protected List<Findings> findings() {
        JqFiles files = JqFiles.of(this.repositoryRoot());
        this.getLog().info("jq conditions read in " + files.modules().size() + " module(s)");
        return files.conditions();
    }
}
