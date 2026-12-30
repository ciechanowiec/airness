package eu.ciechanowiec.airness.maven.shipped;

import com.fasterxml.jackson.databind.node.ObjectNode;
import eu.ciechanowiec.airness.governance.artifact.FileDigest;
import eu.ciechanowiec.airness.governance.artifact.Sidecars;
import eu.ciechanowiec.airness.governance.content.ProvenanceCheck;
import eu.ciechanowiec.airness.governance.notices.NoticeComponent;
import eu.ciechanowiec.airness.governance.report.LicenseClass;
import eu.ciechanowiec.airness.governance.report.ReportLicensePolicy;
import eu.ciechanowiec.airness.maven.npm.ShippedPackage;
import eu.ciechanowiec.airness.maven.report.evidence.ModuleArtifacts;
import eu.ciechanowiec.airness.maven.report.evidence.SpdxLicenses;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.maven.artifact.Artifact;
import org.apache.maven.plugin.logging.Log;
import org.apache.maven.project.MavenProject;

/**
 * Every third-party component a module's product ships.
 *
 * <p>They are the Maven dependencies outside the module's own group, what the Spring Boot plugin adds to an archive it
 * repackages, and what the module and the sibling modules inside its product bring themselves: the npm packages their
 * node projects reach, with the ones those carry inside themselves, and the files whose provenance they declare. A
 * sibling the build holds is read from its project. One resolved from a repository, as in a build of a single module,
 * is
 * read from what it published: the declarations beside the files of its archive and the npm packages its SBOM lists.
 *
 * @param metadata the reader of supplier POMs
 * @param policy   the license policy
 * @param sources  the resolver of what a component published beside its archive
 * @param reactor  the modules the build holds
 * @param skipping whether the build skips the gates that write the npm inventories
 * @param log      where an incomplete component is reported
 */
record ShippedInventory(
    MavenLicenseMetadata metadata, ReportLicensePolicy policy, ComponentSources sources, List<MavenProject> reactor,
    boolean skipping, Log log
) {

    ShippedInventory {
        reactor = List.copyOf(reactor);
    }

    /**
     * Reads the components of a module's product.
     *
     * @param module the module, with its runtime dependencies resolved
     * @return the Maven components, then what the module and its siblings bring
     */
    List<ShippedComponent> of(MavenProject module) {
        Stream<ShippedComponent> dependencies = ThirdPartyNoticesMojo.thirdParty(module).stream().map(this::maven);
        Stream<ShippedComponent> launcher = BootLauncher.artifacts(module).stream().map(this.sources::located)
            .map(this::maven);
        List<String> own = DeclaredFiles.ownLicenses(module);
        Stream<ShippedComponent> siblings = SiblingModules.of(module).stream()
            .flatMap(sibling -> this.sibling(sibling, own));
        return Stream.of(dependencies, launcher, this.brought(module, own, Optional.empty()), siblings)
            .flatMap(Function.identity()).toList();
    }

    private Stream<ShippedComponent> sibling(Artifact artifact, List<String> own) {
        return SiblingModules.built(artifact, this.reactor)
            .map(project -> this.brought(project, own, Optional.of(artifact)))
            .orElseGet(() -> this.published(artifact, own));
    }

    // What a module brings itself, for itself or as the sibling the artifact names. A file is the project's own work
    // when it is under a license of the product that ships it.
    private Stream<ShippedComponent> brought(
        MavenProject module, List<String> own, Optional<Artifact> sibling
    ) {
        Stream<ShippedComponent> packages = ShippedPackage.of(module, this.skipping, this.log).stream()
            .map(shipped -> this.npm(shipped, sibling));
        Stream<ShippedComponent> files = DeclaredFiles.of(module, own).stream().map(
            file -> declared(file, sibling)
        );
        return Stream.concat(packages, files);
    }

    private ShippedComponent maven(Artifact artifact) {
        List<String> declared = this.metadata.declarations(artifact);
        Optional<Path> archive = Optional.ofNullable(artifact.getFile()).map(File::toPath);
        Optional<LicenseMetadata> verified = archive.flatMap(_ -> MavenLicenseMetadata.verified(artifact, declared));
        List<String> licenses = verified.map(entry -> List.of(entry.license())).orElse(declared);
        Map<String, String> texts = Stream.concat(
            archive.map(ReportNotices::read).stream().flatMap(read -> read.entrySet().stream()),
            verified.stream().flatMap(entry -> entry.texts().entrySet().stream())
        ).collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue, (first, _) -> first));
        String source = this.copyleft(licenses) ? this.sources(artifact) : "";
        Map<String, String> notices = texts.isEmpty() && copyrighted(this.policy, licenses)
            ? this.sources.copyrights(artifact) : texts;
        ObjectNode location = GeneratedNotices.location(GeneratedNotices.MAVEN);
        archive.ifPresent(file -> location.put(GeneratedNotices.ARCHIVE, file.toString()));
        ListedComponent.coordinate(location, artifact).put(GeneratedNotices.DECLARED, String.join(" OR ", licenses));
        return new ShippedComponent(
            new NoticeComponent(ModuleArtifacts.identity(artifact), licenses, source, notices), location
        );
    }

    private String sources(Artifact artifact) {
        String coordinate = ComponentSources.coordinate(artifact);
        return this.metadata.scm(artifact).map(url -> url + ", and the Maven Central artifact " + coordinate)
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

    private boolean copyleft(List<String> licenses) {
        return this.policy.classification(licenses) == LicenseClass.WEAK_COPYLEFT;
    }

    // A sibling's node project carries the sibling's name before its key, so that no gate of this module's own node
    // projects takes the package for one of theirs.
    private ShippedComponent npm(ShippedPackage shipped, Optional<Artifact> sibling) {
        List<String> licenses = SpdxLicenses.alternatives(shipped.license());
        String source = this.copyleft(licenses) ? page(shipped) : "";
        String project = sibling.map(artifact -> artifact.getArtifactId() + ':').orElse("") + shipped.project();
        ObjectNode location = GeneratedNotices.location(GeneratedNotices.NPM).put("package", shipped.name())
            .put("version", shipped.version()).put("project", project);
        ListedComponent.edges(location, shipped.edges(), sibling);
        return new ShippedComponent(
            new NoticeComponent(shipped.purl(), licenses, source, shipped.notices()),
            location.put(GeneratedNotices.DECLARED, shipped.license())
        );
    }

    // A carried package that states no release of its own is obtained only with the package that carries it.
    private static String page(ShippedPackage shipped) {
        return shipped.edges().carried().filter(carried -> !carried.released()).map(
            carried -> page(carried.carrierName(), carried.carrierVersion()) + ", which carries it at " + carried.path()
        ).orElseGet(() -> page(shipped.name(), shipped.version()));
    }

    private static String page(String name, String version) {
        return "https://www.npmjs.com/package/" + name + "/v/" + version;
    }

    private static ShippedComponent declared(DeclaredFile file, Optional<Artifact> sibling) {
        ObjectNode location = GeneratedNotices.location(GeneratedNotices.FILE)
            .put(GeneratedNotices.DECLARED, file.declaration().license()).put(
                GeneratedNotices.FILE_NAME, file.fileName()
            );
        // The build can filter a text file it copies, so only a binary is known by its bytes.
        if (file.origin() == DeclaredFile.Origin.COMMITTED && ProvenanceCheck.binary(file.declaration().file())) {
            location.put(GeneratedNotices.DIGEST, FileDigest.of(file.source()));
        }
        ListedComponent.carrier(location, sibling);
        return new ShippedComponent(file.component(), location);
    }

    // A sibling this build does not hold says in its archive which files it declares, and in its SBOM which npm
    // packages it ships, whose license files only a build that holds the sibling can quote.
    private Stream<ShippedComponent> published(Artifact artifact, List<String> own) {
        Optional<Path> archive = Optional.ofNullable(artifact.getFile()).map(File::toPath)
            .filter(file -> file.toString().endsWith(".jar") && Files.isRegularFile(file));
        Stream<ShippedComponent> files = archive.stream().flatMap(jar -> packed(artifact, jar, own));
        List<ShippedPackage> packages = this.sources.sbom(artifact).map(PublishedPackages::of)
            .orElseGet(() -> this.unlisted(artifact, archive));
        if (!packages.isEmpty()) {
            this.log.warn(
                ModuleArtifacts.identity(artifact) + " is no module of this build, so the notices name the "
                    + packages.size() + " npm package(s) it ships without their license files; build both together,"
                    + " as with --also-make, to quote them"
            );
        }
        return Stream.concat(files, packages.stream().map(shipped -> this.npm(shipped, Optional.of(artifact))));
    }

    // Two siblings can pack files under one entry name, so each is named with the sibling that carries it.
    private static Stream<ShippedComponent> packed(Artifact artifact, Path archive, List<String> own) {
        return Sidecars.of(archive).entrySet().stream().filter(file -> !own.contains(file.getValue().license())).map(
            file -> {
                ObjectNode location = GeneratedNotices.location(GeneratedNotices.FILE)
                    .put(GeneratedNotices.DECLARED, file.getValue().license())
                    .put(GeneratedNotices.FILE_NAME, String.valueOf(file.getValue().file().getFileName()))
                    .put(GeneratedNotices.DIGEST, FileDigest.of(archive, file.getKey()));
                ListedComponent.carrier(location, Optional.of(artifact));
                String name = ModuleArtifacts.identity(artifact) + '/' + file.getKey();
                return new ShippedComponent(DeclaredFiles.component(name, file.getValue()), location);
            }
        );
    }

    // A sibling released without an SBOM ships what its archive says. One whose own notices name npm packages has an
    // SBOM that lists them, so a build that cannot read it would leave them out without a word.
    private List<ShippedPackage> unlisted(Artifact artifact, Optional<Path> archive) {
        String identity = ModuleArtifacts.identity(artifact);
        if (archive.filter(jar -> PublishedPackages.named(jar, LibraryNotices.directory(artifact))).isPresent()) {
            throw new IllegalStateException(
                "The SBOM of " + identity + " could not be resolved, and its notices name npm packages that this"
                    + " product ships: make the artifact " + artifact.getGroupId() + ':' + artifact.getArtifactId()
                    + ":json:cyclonedx:" + artifact.getVersion() + " available, or build both together, as with"
                    + " --also-make"
            );
        }
        this.log.warn(identity + " published no SBOM this build can read, so the notices name only the files it packs");
        return List.of();
    }
}
