package eu.ciechanowiec.airness.maven.repository;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.content.ProvenanceCheck;
import eu.ciechanowiec.airness.governance.report.LicenseClass;
import eu.ciechanowiec.airness.governance.report.ReportLicensePolicy;
import eu.ciechanowiec.airness.maven.AbstractRepositoryMojo;
import eu.ciechanowiec.airness.maven.node.RootLicenses;
import eu.ciechanowiec.airness.maven.report.evidence.DownloadExecutions;
import eu.ciechanowiec.airness.maven.report.evidence.MavenReportPolicy;
import eu.ciechanowiec.airness.maven.report.evidence.SpdxLicenses;
import java.util.List;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;

/**
 * Every committed binary of a kind that is usually someone else's work declares its provenance beside it, under a
 * license the allowlist admits or the project's own, and so does every file the build of a module in the reactor
 * downloads, in that module. The declaration a module commits for a component its dependency embeds answers to the
 * same allowlist.
 */
@Mojo(name = "provenance", defaultPhase = LifecyclePhase.PACKAGE, threadSafe = true)
public final class ProvenanceMojo extends AbstractRepositoryMojo {

    @Override
    protected List<Findings> findings() {
        ReportLicensePolicy policy = MavenReportPolicy.from(this.project());
        List<String> own = RootLicenses.of(this.project(), this.repositoryRoot());
        return new ProvenanceCheck(
            this.repositoryRoot(),
            license -> own.contains(license)
                || policy.classification(SpdxLicenses.alternatives(license)) != LicenseClass.OUTSIDE_POLICY,
            this.session().getProjects().stream().flatMap(module -> DownloadExecutions.of(module).stream()).toList()
        ).findings();
    }
}
