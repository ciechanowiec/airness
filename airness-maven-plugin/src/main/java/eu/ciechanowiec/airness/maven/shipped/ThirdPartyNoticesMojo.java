package eu.ciechanowiec.airness.maven.shipped;

import com.fasterxml.jackson.databind.node.ObjectNode;
import eu.ciechanowiec.airness.governance.notices.ProductLicense;
import eu.ciechanowiec.airness.governance.notices.ThirdPartyNotices;
import eu.ciechanowiec.airness.governance.report.ReportLicensePolicy;
import eu.ciechanowiec.airness.maven.JarPackaging;
import eu.ciechanowiec.airness.maven.RepositoryProjects;
import eu.ciechanowiec.airness.maven.report.evidence.MavenReportPolicy;
import eu.ciechanowiec.airness.maven.report.evidence.ModuleArtifacts;
import eu.ciechanowiec.airness.maven.report.evidence.SpdxLicenses;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import javax.inject.Inject;
import org.apache.maven.artifact.Artifact;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.model.Developer;
import org.apache.maven.model.License;
import org.apache.maven.model.Organization;
import org.apache.maven.model.Plugin;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.plugins.annotations.ResolutionScope;
import org.apache.maven.project.MavenProject;
import org.apache.maven.project.ProjectBuilder;
import org.eclipse.aether.RepositorySystem;
import org.jspecify.annotations.Nullable;

/**
 * Generates the third-party notices a module's product carries inside itself.
 *
 * <p>The notices cover what the product can ship: the module's runtime Maven dependencies outside its own group that
 * its shade configurations copy or carry whole, all of them when it does not shade, what the Spring Boot plugin adds to
 * an archive it repackages, the npm packages its node projects reach through their dependencies, the binaries beneath
 * it that declare a provenance other than the project's own, and what the sibling modules inside the product bring in
 * the last two ways. Each is named with the license the product takes it under, the license files it carries and, for
 * a copyleft one, where its source is obtained. A component under MIT, ISC or a BSD license that carries no license
 * file of its own is named with the copyright lines the leading comments of its source files state, read from its
 * sources artifact, because those licenses ask for that notice. They are written under {@code target/airness/notices}
 * with a components file the checks of the finished product and the SBOM read, and with the product's own license,
 * which the notices open by pointing to, so that a product that carries every license but its own does not read as a
 * product under none.
 *
 * <p>A module that repackages, as one declaring the shade, assembly or Spring Boot plugin does, gets the notices and
 * the product license in its compiled output at {@code META-INF/THIRD-PARTY-NOTICES.txt} and
 * {@code META-INF/PRODUCT-LICENSE.txt}, which every one of those plugins packs into the archive it builds. A library's
 * archive is left without them, because it embeds none of its dependencies, and a notices file in that place would
 * reach every archive that shades it as a claim about components that archive does not hold. A library that packs
 * third-party files itself gets notices of those alone, as {@link LibraryNotices} describes.
 *
 * <p>The goal runs whatever {@code skipTests} says, because it writes what the product ships rather than judging
 * anything: a build that skips the checks still produces a product that must carry its notices.
 */
@Mojo(
    name = "third-party-notices", defaultPhase = LifecyclePhase.PREPARE_PACKAGE,
    requiresDependencyResolution = ResolutionScope.RUNTIME, threadSafe = true
)
public final class ThirdPartyNoticesMojo extends AbstractMojo {

    private static final String META = "META-INF";
    private static final String POM = "pom";
    private static final Set<String> REPACKAGING = Set.of(
        ShadeArtifacts.SHADE, ShadeArtifacts.ASSEMBLY,
        BootLauncher.PLUGIN
    );

    private final ProjectBuilder builder;
    private final RepositorySystem repositories;

    @Parameter(defaultValue = "${project}", readonly = true, required = true)
    private @Nullable MavenProject project;

    @Parameter(defaultValue = "${session}", readonly = true, required = true)
    private @Nullable MavenSession session;

    @Parameter(defaultValue = "${project.build.outputDirectory}", readonly = true, required = true)
    private @Nullable String mainOutput;

    /**
     * Whether the build skips tests and the gates that write the npm inventory with them.
     */
    @Parameter(property = "skipTests", defaultValue = "false")
    private boolean skipping;

    /**
     * Reads supplier POMs with Maven's effective model builder and resolves the sources of a component whose
     * copyright only its source states.
     *
     * @param builder      Maven model builder
     * @param repositories Maven's artifact resolver
     */
    @Inject
    public ThirdPartyNoticesMojo(ProjectBuilder builder, RepositorySystem repositories) {
        this.builder = builder;
        this.repositories = repositories;
    }

    @Override
    public void execute() {
        MavenProject module = this.project();
        if (!RepositoryProjects.harnessParent(module)) {
            ReportLicensePolicy policy = MavenReportPolicy.from(module);
            this.write(module, policy, this.inventory(policy).of(module));
        }
    }

    private void write(MavenProject module, ReportLicensePolicy policy, List<ShippedComponent> shipped) {
        ProductLicense license = product(module);
        ThirdPartyNotices notices = new ThirdPartyNotices(
            policy, shipped.stream().map(ShippedComponent::notice).toList(), license
        );
        List<ObjectNode> entries = shipped.stream().map(
            component -> component.location().put(GeneratedNotices.NAME, component.notice().name())
                .put("license", notices.license(component.notice()))
                .put(GeneratedNotices.LGPL, notices.lgplOnly(component.notice()))
        ).toList();
        String text = shipped.isEmpty() ? "" : notices.text();
        List<Path> outputs = POM.equals(module.getPackaging()) ? List.of() : List.of(Path.of(this.mainOutput()));
        new GeneratedNotices(Path.of(module.getBuild().getDirectory())).write(text, license.text(), entries, outputs);
        this.place(ThirdPartyNotices.FILE, text, repackages(module));
        this.place(ProductLicense.FILE, text.isEmpty() ? "" : license.text(), repackages(module));
        if (JarPackaging.produced(module.getPackaging())) {
            new LibraryNotices(module, Path.of(this.mainOutput())).place(shipped, policy, license);
        }
        this.getLog().info("Third-party notices name " + notices.components().size() + " component(s)");
    }

    private ShippedInventory inventory(ReportLicensePolicy policy) {
        MavenSession current = this.session();
        return new ShippedInventory(
            new MavenLicenseMetadata(this.builder, current.getProjectBuildingRequest()), policy,
            new ComponentSources(
                this.repositories, current.getRepositorySession(),
                current.getCurrentProject().getRemoteProjectRepositories(), this.getLog()
            ), current.getProjects(), this.skipping, this.getLog()
        );
    }

    /*
     * A dependency the shade's artifact set leaves out is not in the product, unless a shade configuration carries its
     * archive whole, so the notices name only what the product ships.
     */
    static List<Artifact> thirdParty(MavenProject module) {
        return ShadeArtifacts.shipped(module, module.getArtifacts())
            .filter(artifact -> !artifact.getGroupId().equals(module.getGroupId()))
            .filter(artifact -> Optional.ofNullable(artifact.getFile()).isPresent())
            .sorted(Comparator.comparing(ModuleArtifacts::identity))
            .toList();
    }

    /**
     * The license of the module's product, from what its model states: its name and version, the licenses of the
     * project, the year the project began, and its organization or, when it names none, its developers.
     *
     * @param module the module
     * @return the product license
     */
    static ProductLicense product(MavenProject module) {
        List<String> licenses = module.getLicenses().stream().map(License::getName).filter(Objects::nonNull).toList();
        String holder = Optional.ofNullable(module.getOrganization()).map(Organization::getName)
            .filter(name -> !name.isBlank())
            .orElseGet(
                () -> module.getDevelopers().stream().map(Developer::getName).filter(Objects::nonNull)
                    .collect(Collectors.joining(", "))
            );
        Map<String, String> texts = licenses.stream().distinct()
            .flatMap(id -> SpdxLicenses.text(id).map(text -> Map.entry(id, text)).stream())
            .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue));
        String name = Optional.ofNullable(module.getName()).filter(value -> !value.isBlank())
            .orElse(module.getArtifactId());
        return new ProductLicense(
            name, Optional.ofNullable(module.getVersion()).orElse(""), licenses, holder,
            Optional.ofNullable(module.getInceptionYear()).orElse(""), texts
        );
    }

    private void place(String file, String text, boolean repackages) {
        Path placed = Path.of(this.mainOutput()).resolve(META).resolve(file);
        try {
            if (text.isEmpty() || !repackages) {
                Files.deleteIfExists(placed);
                return;
            }
            Files.createDirectories(placed.getParent());
            Files.writeString(placed, text);
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not place " + file + " at " + placed, exception);
        }
    }

    /**
     * Whether a module's archive embeds its dependencies: a module that declares the shade, assembly or Spring Boot
     * plugin does, whether it binds the repackaging goal or names it on the command line.
     *
     * @param module the module
     * @return whether the module repackages
     */
    static boolean repackages(MavenProject module) {
        return module.getBuildPlugins().stream()
            .map(Plugin::getKey).anyMatch(REPACKAGING::contains);
    }

    private MavenProject project() {
        return Objects.requireNonNull(this.project, "Maven did not inject the current project");
    }

    private MavenSession session() {
        return Objects.requireNonNull(this.session, "Maven did not inject the current session");
    }

    private String mainOutput() {
        return Objects.requireNonNull(this.mainOutput, "Maven did not inject the main output path");
    }
}
