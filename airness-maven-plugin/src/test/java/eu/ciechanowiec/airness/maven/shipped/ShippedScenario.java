package eu.ciechanowiec.airness.maven.shipped;

import java.nio.file.Path;
import java.util.function.Supplier;
import org.apache.maven.project.MavenProject;

/**
 * A module ready for its SBOM to be rewritten.
 *
 * @param project  the module, with its dependencies resolved, which a test goes on to change
 * @param finished its finished archive
 * @param bom      its SBOM
 */
public record ShippedScenario(Supplier<MavenProject> project, Path finished, Path bom) {

    /**
     * The module itself rather than a copy, so what a test changes is what the code under test reads.
     *
     * @return the module
     */
    public MavenProject module() {
        return this.project.get();
    }
}
