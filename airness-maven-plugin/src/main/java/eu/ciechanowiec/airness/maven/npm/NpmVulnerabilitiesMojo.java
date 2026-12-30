package eu.ciechanowiec.airness.maven.npm;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.maven.AbstractGovernanceMojo;
import eu.ciechanowiec.airness.maven.report.evidence.OsvScan;
import java.util.List;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;

/**
 * No npm package a declared node project resolves, and neither the Node.js nor the pnpm the toolchain runs it with, has
 * a known vulnerability that the project has not explained.
 *
 * <p>Bound at {@code package} under the extended profile, beside the scan of the Maven dependencies and fed by the
 * same inventory as {@code npm-dependencies}, so a vulnerable package fails before the browser sweep runs
 * and the images are built. The compliance report looks the packages up again when the build
 * closes, together with the ones only an image holds, because an advisory can be published in between.
 */
@Mojo(name = "npm-vulnerabilities", defaultPhase = LifecyclePhase.PACKAGE, threadSafe = true)
public final class NpmVulnerabilitiesMojo extends AbstractGovernanceMojo {

    @Override
    protected boolean applies() {
        return !NpmEvidence.of(this.project()).isEmpty();
    }

    @Override
    protected List<Findings> findings() {
        List<NpmEvidence> evidence = NpmEvidence.of(this.project());
        this.getLog().info("Vulnerability check asks OSV about the npm packages of " + evidence.size() + " project(s)");
        return NpmVulnerabilities.of(evidence, OsvScan.of(OsvScan.PUBLIC), this.project().getId()).findings();
    }
}
