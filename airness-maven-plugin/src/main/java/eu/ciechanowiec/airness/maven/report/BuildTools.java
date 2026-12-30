package eu.ciechanowiec.airness.maven.report;

import eu.ciechanowiec.airness.governance.container.ImageReference;
import eu.ciechanowiec.airness.governance.report.ReportPackage;
import eu.ciechanowiec.airness.governance.report.ReportUse;
import eu.ciechanowiec.airness.maven.AirnessCoordinates;
import eu.ciechanowiec.airness.maven.report.evidence.OsvAdvisory;
import eu.ciechanowiec.airness.maven.report.evidence.OsvScan;
import eu.ciechanowiec.airness.maven.report.evidence.RuntimeQueries;
import eu.ciechanowiec.airness.maven.toolchain.manifest.ToolchainManifest;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.stream.Stream;
import org.apache.maven.project.MavenProject;

/**
 * The tools one build runs for all of its modules: the JDK and the Maven the toolchain pins, and every tool the build
 * ran as a container.
 *
 * <p>The report lists the JDK and Maven by the archives the toolchain installs on this platform. It looks both up
 * like the Node.js the node gates run. It lists a container tool by its image, with the digest that pins it and the
 * license the project that publishes the tool declares. A container tool isn't looked up: its image
 * also holds an operating system and libraries, in which some advisory is nearly always open, so a lookup would fail
 * every build over software that never ships. The freshness check holds the image current.
 *
 * @param manifest the toolchain manifest
 * @param platform the platform, as the manifest names it, such as {@code macos-arm64}
 * @param images   the images the build ran, each pinned by its digest
 * @param answers  the module whose suppression documents answer for the JDK and Maven, whether the build selected it or
 *                 not
 */
record BuildTools(ToolchainManifest manifest, String platform, List<String> images, MavenProject answers) {

    private static final String LICENSES = "/eu/ciechanowiec/airness/scanners/tool-licenses.properties";
    private static final String JDK = "jdk";
    private static final String MAVEN = "maven";
    private static final char SEPARATOR = '/';

    BuildTools {
        images = List.copyOf(images);
    }

    /**
     * The tools of this build.
     *
     * @param images  the images the build ran
     * @param reactor every module of the repository, the ones the build left out included
     * @return the tools, with the JDK and Maven the installed Airness release pins for the platform this JVM runs on,
     *         answered for by the root module, or by the first module that scans its dependencies when the root scans
     *         none
     */
    static BuildTools of(List<String> images, List<MavenProject> reactor) {
        List<MavenProject> scanning = reactor.stream()
            .filter(project -> AirnessCoordinates.bindsGoal(project.getBuildPlugins(), "plugin-inputs")).toList();
        return new BuildTools(
            ToolchainManifest.shipped(), ToolchainManifest.platform(), images,
            ReportProjects.root(scanning.isEmpty() ? reactor : scanning)
        );
    }

    /**
     * The module the tools are listed under: the one that answers for the JDK and Maven, or the first when the build
     * left it out.
     *
     * @param projects the modules the report covers
     * @return the module's id
     */
    String owner(List<MavenProject> projects) {
        return projects.stream().map(MavenProject::getId).filter(this.answers.getId()::equals).findFirst()
            .orElseGet(() -> projects.getFirst().getId());
    }

    /**
     * The tools as the report lists them.
     *
     * @param module the module they are listed under
     * @return the JDK, then Maven, then each container tool
     */
    List<ReportPackage> packages(String module) {
        ReportPackage java = this.manifest.listed(JDK, this.jdk(), this.platform, module);
        ReportPackage maven = this.manifest.listed(MAVEN, this.maven(), this.platform, module);
        List<ReportUse> uses = List.of(ReportUse.tool(module));
        Properties licenses = licenses();
        Stream<ReportPackage> containers = this.images.stream().distinct().map(ImageReference::parse)
            .map(image -> new ReportPackage(address(image), List.of(license(licenses, image)), uses, Map.of()));
        return Stream.concat(Stream.of(java, maven), containers).toList();
    }

    /**
     * What OSV holds about the tools, which is what it holds about the JDK and Maven.
     *
     * @param osv    the vulnerability database
     * @param module the module the findings are reported under
     * @return the advisories
     */
    List<OsvAdvisory> findings(OsvScan osv, String module) {
        return osv.findingsOf(RuntimeQueries.all(List.of(this.jdk(), this.maven())), module);
    }

    private String jdk() {
        return RuntimeQueries.TOOLCHAIN + "openjdk@" + URLEncoder.encode(
            this.manifest.version(JDK), StandardCharsets.UTF_8
        );
    }

    private String maven() {
        return RuntimeQueries.TOOLCHAIN + MAVEN + '@' + this.manifest.version(MAVEN);
    }

    // The package URL of an image, whose checksum is the digest that pins it. An image of a registry other than Docker
    // Hub names that registry beside its path.
    private static String address(ImageReference image) {
        String digest = image.digest().orElseThrow(
            () -> new IllegalStateException("The build ran " + image.raw() + ", which no digest pins")
        );
        String repository = image.repository();
        int host = repository.indexOf(SEPARATOR);
        boolean registry = host > 0 && repository.substring(0, host).indexOf('.') >= 0;
        String path = registry ? repository.substring(host + 1) : repository;
        return ReportPackage.CONTAINER + path + image.tag().map(tag -> '@' + tag).orElse("") + "?checksum=" + digest
            + (registry ? "&repository_url=" + repository.substring(0, host) : "");
    }

    private static String license(Properties licenses, ImageReference image) {
        return Optional.ofNullable(licenses.getProperty(image.repository())).orElseThrow(
            () -> new IllegalStateException(
                "Airness records no license of " + image.repository()
                    + ", which the build ran as a container; add it to "
                    + LICENSES
            )
        );
    }

    private static Properties licenses() {
        URL resource = Optional.ofNullable(BuildTools.class.getResource(LICENSES))
            .orElseThrow(() -> new IllegalStateException("Airness carries no " + LICENSES));
        try (InputStream input = resource.openStream()) {
            Properties licenses = new Properties();
            licenses.load(input);
            return licenses;
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not read " + LICENSES, exception);
        }
    }
}
