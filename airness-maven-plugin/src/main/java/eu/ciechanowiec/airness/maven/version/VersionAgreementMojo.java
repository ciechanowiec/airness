package eu.ciechanowiec.airness.maven.version;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.container.NamedImage;
import eu.ciechanowiec.airness.governance.version.ImageAgreementCheck;
import eu.ciechanowiec.airness.governance.version.ImageMinimumCheck;
import eu.ciechanowiec.airness.governance.version.PackageAgreementCheck;
import eu.ciechanowiec.airness.governance.version.RuntimeImageCheck;
import eu.ciechanowiec.airness.maven.AbstractRepositoryMojo;
import eu.ciechanowiec.airness.maven.RepositoryProjects;
import eu.ciechanowiec.airness.maven.node.project.DeclaredPackages;
import eu.ciechanowiec.airness.maven.toolchain.manifest.ToolchainManifest;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;

/**
 * The repository names one version of each container image and each npm package, its Dockerfiles run the Node.js and
 * the Java the build tests with, and its databases and caches are no older than Airness requires.
 *
 * <p>Everything is read from the working tree, so the goal needs no network. The versions of the managed services an
 * OpenTofu configuration names are compared with these images by {@code opentofu}, which runs OpenTofu to read them.
 *
 * <p>The build of Airness itself passes over the consumer fixtures of its integration suite, which name old versions
 * on purpose.
 */
@Mojo(name = "version-agreement", defaultPhase = LifecyclePhase.PROCESS_TEST_CLASSES, threadSafe = true)
public final class VersionAgreementMojo extends AbstractRepositoryMojo {

    private static final String FIXTURES = "airness-it/fixtures/";

    @Override
    protected List<Findings> findings() {
        Path root = this.repositoryRoot();
        List<Path> projects = ReactorNodeProjects.of(this.session().getProjects());
        List<NamedImage> images = this.judged(ProjectImages.from(root, this.reactorSourceRoots(), projects));
        ImageAgreementCheck agreement = new ImageAgreementCheck(images);
        PackageAgreementCheck packages = new PackageAgreementCheck(DeclaredPackages.in(root, projects));
        this.getLog().info(
            "Version agreement compared " + agreement.scanned() + " container image reference(s) and "
                + packages.scanned() + " npm dependency declaration(s)"
        );
        ToolchainManifest toolchain = ToolchainManifest.shipped();
        return Stream.of(
            new RuntimeImageCheck(
                this.judged(ProjectImages.inDockerfiles(root)), toolchain.version("node"), toolchain.version("jdk")
            ).findings(),
            new ImageMinimumCheck(images).findings(),
            agreement.findings(),
            packages.findings()
        ).flatMap(List::stream).toList();
    }

    private List<NamedImage> judged(List<NamedImage> images) {
        boolean self = RepositoryProjects.selfTree(this.project(), this.repositoryRoot());
        return images.stream().filter(image -> !self || !image.location().startsWith(FIXTURES)).toList();
    }
}
