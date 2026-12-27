package eu.ciechanowiec.airness.maven.shipped;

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
 * The {@code bom.json} of a module, rewritten after its product is finished as {@link ShippedSbom} describes, each
 * archive a dependency nests under the licenses its published POM declares.
 */
@UtilityClass
public final class ShippedSbomFile {

    private static final String BOM = "bom.json";

    /**
     * Rewrites a module's SBOM after its product is finished.
     *
     * @param module   the module, with its runtime dependencies resolved, whose build directory holds the
     *                 {@code bom.json} the CycloneDX Maven plugin wrote and the components its notices name
     * @param finished the module's finished archive, empty for a module that builds none
     * @param builder  Maven's model builder, which reads the published POM of an archive nested in a dependency
     * @param request  the active model-building settings
     * @return what the SBOM says now that the plugin's did not, or empty when it needed nothing
     */
    @SneakyThrows
    public static Optional<String> rewrite(
        MavenProject module, Optional<Path> finished, ProjectBuilder builder, ProjectBuildingRequest request
    ) {
        Path build = Path.of(module.getBuild().getDirectory());
        List<ListedComponent> listed = new GeneratedNotices(build).listed();
        Optional<ShippedSbom.Shipped> archive = finished.filter(_ -> ThirdPartyNoticesMojo.repackages(module))
            .map(file -> shipped(module, file, new MavenLicenseMetadata(builder, request)));
        if (archive.isEmpty() && listed.isEmpty()) {
            return Optional.empty();
        }
        Path bom = build.resolve(BOM);
        String before = read(bom);
        ShippedSbom.Rewritten rewritten = ShippedSbom.rewrite(before, archive, listed);
        if (!rewritten.json().equals(before)) {
            Files.writeString(bom, rewritten.json());
        }
        return Optional.of(
            "The SBOM marks " + rewritten.excluded() + " component(s) the archive leaves out as excluded, lists "
                + rewritten.embedded() + " component(s) its dependencies carry inside it and " + rewritten.listed()
                + " more the notices name"
        );
    }

    /**
     * The archives the SBOM marks as left out of the product.
     *
     * @param build the module's build directory
     * @return the file name of each excluded component's archive, none when the build wrote no SBOM
     */
    @SneakyThrows
    public static List<String> excluded(Path build) {
        Path bom = build.resolve(BOM);
        return Files.isRegularFile(bom) ? ShippedSbom.excluded(Files.readString(bom)) : List.of();
    }

    private static ShippedSbom.Shipped shipped(MavenProject module, Path finished, MavenLicenseMetadata metadata) {
        List<Artifact> artifacts = ShadeArtifacts.shipped(module, module.getArtifacts())
            .sorted(Comparator.comparing(ModuleArtifacts::identity)).toList();
        return new ShippedSbom.Shipped(
            artifacts, metadata.licensed(EmbeddedComponents.carried(module, artifacts, finished))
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
