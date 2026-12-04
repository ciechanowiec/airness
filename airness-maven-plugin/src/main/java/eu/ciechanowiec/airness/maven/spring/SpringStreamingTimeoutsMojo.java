package eu.ciechanowiec.airness.maven.spring;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.streaming.StreamingTimeoutCheck;
import eu.ciechanowiec.airness.governance.streaming.StreamingTimeoutInputs;
import eu.ciechanowiec.airness.maven.AbstractGovernanceMojo;
import java.util.List;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.ResolutionScope;

/**
 * Binds streaming timeout declarations to the production application's startup evidence.
 */
@Mojo(
    name = "spring-streaming-timeouts", defaultPhase = LifecyclePhase.VERIFY, threadSafe = true,
    requiresDependencyResolution = ResolutionScope.COMPILE_PLUS_RUNTIME
)
public final class SpringStreamingTimeoutsMojo extends AbstractGovernanceMojo {

    @Override
    protected boolean applies() {
        return this.hasModuleJava();
    }

    @Override
    protected List<Findings> findings() {
        StreamingTimeoutScope scope = new StreamingTimeoutScope(
            this.repositoryRoot(), this.project(),
            this.session().getAllProjects(), this.session().getStartTime().toInstant().toEpochMilli()
        );
        StreamingTimeoutInputs inputs = scope.inputs();
        StreamingTimeoutCheck check = new StreamingTimeoutCheck(
            inputs,
            StreamingTimeoutInputs.beside(scope.evidence()), scope.evidence()
        );
        this.getLog().info("Streaming timeouts: " + check.assessed() + " assessed context(s)");
        return check.findings();
    }
}
