package eu.ciechanowiec.airness.maven.report;

import java.nio.file.Path;
import org.apache.maven.project.MavenProject;

/**
 * A module ready for its SBOM to be rewritten.
 *
 * @param module   the module, with its dependencies resolved
 * @param finished its finished archive
 * @param bom      its SBOM
 */
record ShippedScenario(MavenProject module, Path finished, Path bom) {
}
