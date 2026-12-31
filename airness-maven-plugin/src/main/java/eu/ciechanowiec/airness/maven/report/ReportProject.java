package eu.ciechanowiec.airness.maven.report;

import eu.ciechanowiec.airness.governance.Repository;
import eu.ciechanowiec.airness.governance.report.ReportLicensePolicy;
import eu.ciechanowiec.airness.maven.report.evidence.MavenReportPolicy;
import java.nio.file.Path;
import org.apache.maven.project.MavenProject;

/**
 * Project facts needed by the report after Maven has supplied its effective model.
 *
 * @param root   repository root
 * @param build  root project's build directory
 * @param name   artifact identifier of the root project
 * @param policy inherited license policy
 */
record ReportProject(Path root, Path build, String name, ReportLicensePolicy policy) {

    static ReportProject from(MavenProject top, MavenProject owner) {
        return new ReportProject(
            Repository.rootFrom(top.getBasedir().toPath()), Path.of(top.getBuild().getDirectory()),
            top.getArtifactId(), MavenReportPolicy.from(owner)
        );
    }
}
