package eu.ciechanowiec.airness.maven.java;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.java.JavadocLinkCheck;
import eu.ciechanowiec.airness.maven.AbstractGovernanceMojo;
import eu.ciechanowiec.airness.maven.Scope;
import java.util.List;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;

/**
 * Javadoc links every type name it uses that the file it sits in could resolve, leaving {@code @code}
 * for the things a link cannot reach.
 */
@Mojo(name = "javadoc-links", defaultPhase = LifecyclePhase.PACKAGE, threadSafe = true)
public final class JavadocLinksMojo extends AbstractGovernanceMojo {

    @Override
    protected boolean applies() {
        return this.hasModuleJava();
    }

    @Override
    protected List<Findings> findings() {
        JavadocLinkCheck check = new JavadocLinkCheck(this.repositoryRoot(), this.moduleSourceRoots());
        this.getLog().info("Javadoc links read " + check.scanned() + " Java source(s)");
        Scope.requireJavaSources(check.scanned(), this.moduleSourceRoots());
        return check.findings();
    }
}
