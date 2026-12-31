package eu.ciechanowiec.airness.maven.report;

import java.util.regex.Pattern;

/**
 * The names of the software report and the SBOM beside it, which tell the project and the commit.
 *
 * @param project the artifact identifier of the root project
 * @param commit  the complete commit
 */
record ReportNames(String project, String commit) {

    private static final int SHORT_COMMIT = 12;
    private static final Pattern UNSAFE = Pattern.compile("[^A-Za-z0-9._-]");

    ReportNames {
        project = UNSAFE.matcher(project).replaceAll("-");
    }

    String report() {
        return "software-report-" + this.stem() + ".pdf";
    }

    String sbom() {
        return "sbom-" + this.stem() + ".json";
    }

    // Whether a build of this project gave a file its name, one of a release before the software report included.
    boolean earlier(String name) {
        return name.matches(
            "(?:software-report-|sbom-|oss-compliance-report-)" + Pattern.quote(this.project)
                + "-[0-9a-f]{12}\\.(?:pdf|json|html)"
        );
    }

    private String stem() {
        return this.project + '-' + this.commit.substring(0, SHORT_COMMIT);
    }
}
