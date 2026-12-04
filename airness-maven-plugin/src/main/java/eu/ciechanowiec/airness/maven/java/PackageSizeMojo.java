package eu.ciechanowiec.airness.maven.java;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.java.PackageSizeCheck;
import eu.ciechanowiec.airness.maven.AbstractGovernanceMojo;
import eu.ciechanowiec.airness.maven.Scope;
import java.util.List;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;

/**
 * No package of the module holds more Java files than one package can cover.
 */
@Mojo(name = "package-size", defaultPhase = LifecyclePhase.PACKAGE, threadSafe = true)
public final class PackageSizeMojo extends AbstractGovernanceMojo {

    @Override
    protected boolean applies() {
        return this.hasModuleJava();
    }

    @Override
    protected List<Findings> findings() {
        PackageSizeCheck check = new PackageSizeCheck(this.repositoryRoot(), this.moduleSourceRoots());
        this.getLog().info("Package size read " + check.scanned() + " Java source(s)");
        Scope.requireJavaSources(check.scanned(), this.moduleSourceRoots());
        return check.findings();
    }
}
