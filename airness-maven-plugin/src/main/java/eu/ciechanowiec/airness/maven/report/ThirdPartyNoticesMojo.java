package eu.ciechanowiec.airness.maven.report;

import com.fasterxml.jackson.databind.node.ObjectNode;
import eu.ciechanowiec.airness.governance.notices.NoticeComponent;
import eu.ciechanowiec.airness.governance.notices.ProductLicense;
import eu.ciechanowiec.airness.governance.notices.ThirdPartyNotices;
import eu.ciechanowiec.airness.governance.report.LicenseClass;
import eu.ciechanowiec.airness.governance.report.ReportLicensePolicy;
import eu.ciechanowiec.airness.maven.RepositoryProjects;
import eu.ciechanowiec.airness.maven.npm.ShippedPackage;
import eu.ciechanowiec.airness.maven.report.evidence.DeclaredFiles;
import eu.ciechanowiec.airness.maven.report.evidence.MavenReportPolicy;
import eu.ciechanowiec.airness.maven.report.evidence.ModuleArtifacts;
import eu.ciechanowiec.airness.maven.report.evidence.SpdxLicenses;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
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
 * its shade configurations copy or carry whole, all of them when it does not shade, the npm packages its node projects
 * reach through their dependencies, and the binaries beneath it that declare a provenance other than the project's
 * own. Each is named with the license the product takes it under, the license files it carries and, for a copyleft
 * one, where its source is obtained. A component under MIT, ISC or a BSD license that carries no license file of its
 * own is named with the copyright lines the leading comments of its source files state, read from its sources
 * artifact, because those licenses ask for that notice. They are written under {@code target/airness/notices} with a
 * components file the checks of the finished product read, and with the product's own license, which the notices
 * open by pointing to, so that a product that carries every license but its own does not read as a product under
 * none.
 *
 * <p>A module that repackages, as one declaring the shade, assembly or Spring Boot plugin does and as a web archive
 * is, gets the notices and the product license in its compiled output at {@code META-INF/THIRD-PARTY-NOTICES.txt}
 * and {@code META-INF/PRODUCT-LICENSE.txt}, which every one of those plugins packs into the archive it builds. A
 * library's archive is left without them, because it embeds nothing, and a notices file in it would reach every
 * archive that shades it as a claim about components that archive does not hold.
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
        ShadeArtifacts.SHADE, "org.apache.maven.plugins:maven-assembly-plugin",
        "org.springframework.boot:spring-boot-maven-plugin"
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
        if (RepositoryProjects.harnessParent(module)) {
            return;
        }
        ReportLicensePolicy policy = MavenReportPolicy.from(module);
        MavenLicenseMetadata metadata = new MavenLicenseMetadata(
            this.builder, this.session().getProjectBuildingRequest()
        );
        List<Map.Entry<NoticeComponent, ObjectNode>> located = new ArrayList<>();
        thirdParty(module).forEach(
            artifact -> located.add(
                Map.entry(
                    this.maven(artifact, metadata, policy), GeneratedNotices.location(GeneratedNotices.MAVEN)
                        .put(GeneratedNotices.ARCHIVE, Objects.requireNonNull(artifact.getFile()).toString())
                )
            )
        );
        ShippedPackage.of(module, this.skipping, this.getLog()).forEach(
            shipped -> located.add(
                Map.entry(
                    npm(shipped, policy), GeneratedNotices.location("npm").put("package", shipped.name())
                        .put("version", shipped.version()).put("project", shipped.project())
                )
            )
        );
        DeclaredFiles.components(module).forEach(
            component -> located.add(Map.entry(component, GeneratedNotices.location("file")))
        );
        ProductLicense license = product(module);
        ThirdPartyNotices notices = new ThirdPartyNotices(
            policy, located.stream().map(Map.Entry::getKey).toList(), license
        );
        List<ObjectNode> entries = located.stream().map(
            entry -> entry.getValue().put(GeneratedNotices.NAME, entry.getKey().name())
                .put("license", notices.license(entry.getKey()))
                .put(GeneratedNotices.LGPL, notices.lgplOnly(entry.getKey()))
        ).toList();
        String text = located.isEmpty() ? "" : notices.text();
        List<Path> outputs = POM.equals(module.getPackaging()) ? List.of() : List.of(Path.of(this.mainOutput()));
        new GeneratedNotices(Path.of(module.getBuild().getDirectory())).write(text, license.text(), entries, outputs);
        this.place(ThirdPartyNotices.FILE, text, repackages(module));
        this.place(ProductLicense.FILE, text.isEmpty() ? "" : license.text(), repackages(module));
        this.getLog().info("Third-party notices name " + notices.components().size() + " component(s)");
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

    private NoticeComponent maven(Artifact artifact, MavenLicenseMetadata metadata, ReportLicensePolicy policy) {
        List<String> declared = metadata.declarations(artifact);
        Optional<LicenseMetadata> verified = MavenLicenseMetadata.verified(artifact, declared);
        List<String> licenses = verified.map(entry -> List.of(entry.license())).orElse(declared);
        Map<String, String> texts = Stream.concat(
            ReportNotices.read(Objects.requireNonNull(artifact.getFile()).toPath()).entrySet().stream(),
            verified.stream().flatMap(entry -> entry.texts().entrySet().stream())
        ).collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue, (first, _) -> first));
        String source = copyleft(policy, licenses) ? sources(artifact, metadata) : "";
        Map<String, String> notices = texts.isEmpty() && copyrighted(policy, licenses)
            ? this.copyrights(artifact) : texts;
        return new NoticeComponent(ModuleArtifacts.identity(artifact), licenses, source, notices);
    }

    private Map<String, String> copyrights(Artifact artifact) {
        MavenSession current = this.session();
        return new ComponentSources(
            this.repositories, current.getRepositorySession(),
            current.getCurrentProject().getRemoteProjectRepositories(), this.getLog()
        ).copyrights(artifact);
    }

    private static String sources(Artifact artifact, MavenLicenseMetadata metadata) {
        String coordinate = ComponentSources.coordinate(artifact);
        return metadata.scm(artifact).map(url -> url + ", and the Maven Central artifact " + coordinate)
            .orElse("the Maven Central artifact " + coordinate);
    }

    /**
     * Whether a component ships under a license whose condition is its copyright notice, which a component without a
     * license file of its own states only in its source.
     *
     * @param policy   the license policy
     * @param licenses the component's declared alternatives
     * @return whether the chosen license is MIT, X11, ISC or a BSD license
     */
    static boolean copyrighted(ReportLicensePolicy policy, List<String> licenses) {
        return policy.classification(licenses) != LicenseClass.OUTSIDE_POLICY
            && SourceCopyrights.LICENSES.contains(policy.chosen(licenses));
    }

    private static NoticeComponent npm(ShippedPackage shipped, ReportLicensePolicy policy) {
        List<String> licenses = SpdxLicenses.alternatives(shipped.license());
        String source = copyleft(policy, licenses)
            ? "https://www.npmjs.com/package/" + shipped.name() + "/v/" + shipped.version() : "";
        return new NoticeComponent(shipped.purl(), licenses, source, shipped.notices());
    }

    private static boolean copyleft(ReportLicensePolicy policy, List<String> licenses) {
        return policy.classification(licenses) == LicenseClass.WEAK_COPYLEFT;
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
     * Whether a module's archive embeds its dependencies: a web archive, or a module that declares the shade, assembly
     * or Spring Boot plugin, whether it binds the repackaging goal or names it on the command line.
     *
     * @param module the module
     * @return whether the module repackages
     */
    static boolean repackages(MavenProject module) {
        return "war".equals(module.getPackaging()) || module.getBuildPlugins().stream()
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
