package eu.ciechanowiec.airness.maven.report;

import eu.ciechanowiec.airness.maven.report.evidence.ModuleArtifacts;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;
import org.apache.maven.artifact.Artifact;
import org.apache.maven.project.MavenProject;
import org.apache.maven.project.ProjectBuilder;
import org.apache.maven.project.ProjectBuildingRequest;

/**
 * The {@code bom.json} of a module that repackages, rewritten after its archive is finished as {@link ShippedSbom}
 * describes, each archive a dependency nests under the licenses its published POM declares.
 */
@UtilityClass
public final class ShippedSbomFile {

    /**
     * Rewrites a repackaging module's SBOM after its archive is finished, and leaves any other module's alone.
     *
     * @param module   the module, with its runtime dependencies resolved, whose build directory holds the
     *                 {@code bom.json} the CycloneDX Maven plugin wrote
     * @param finished the module's finished archive
     * @param builder  Maven's model builder, which reads the published POM of an archive nested in a dependency
     * @param request  the active model-building settings
     * @return how many components were marked excluded and how many embedded ones were listed, or empty when the
     *         module does not repackage
     */
    @SneakyThrows
    public static Optional<String> rewrite(
        MavenProject module, Path finished, ProjectBuilder builder, ProjectBuildingRequest request
    ) {
        if (!ThirdPartyNoticesMojo.repackages(module)) {
            return Optional.empty();
        }
        Path bom = Path.of(module.getBuild().getDirectory(), "bom.json");
        List<Artifact> shipped = ShadeArtifacts.shipped(module, module.getArtifacts())
            .sorted(Comparator.comparing(ModuleArtifacts::identity)).toList();
        String before = read(bom);
        ShippedSbom.Rewritten rewritten = ShippedSbom.rewrite(
            before, shipped,
            new MavenLicenseMetadata(builder, request).licensed(EmbeddedComponents.carried(module, shipped, finished))
        );
        if (!rewritten.json().equals(before)) {
            Files.writeString(bom, rewritten.json());
        }
        return Optional.of(
            "The SBOM marks " + rewritten.excluded() + " component(s) the archive leaves out as excluded and lists "
                + rewritten.embedded() + " component(s) its dependencies carry inside it"
        );
    }

    @SneakyThrows
    private static String read(Path bom) {
        if (!Files.isRegularFile(bom)) {
            throw new IllegalStateException("Missing SBOM " + bom + "; run package first");
        }
        return Files.readString(bom);
    }
}
