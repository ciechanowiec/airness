package eu.ciechanowiec.airness.maven.report;

import com.fasterxml.jackson.databind.JsonNode;
import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.Repository;
import eu.ciechanowiec.airness.governance.container.BaseReleases;
import eu.ciechanowiec.airness.governance.container.DockerfileBase;
import eu.ciechanowiec.airness.governance.report.ReportAdvisory;
import eu.ciechanowiec.airness.governance.report.ReportCounts;
import eu.ciechanowiec.airness.governance.report.ReportImagePackage;
import eu.ciechanowiec.airness.maven.image.DockerImages;
import eu.ciechanowiec.airness.maven.image.ImageCandidate;
import eu.ciechanowiec.airness.maven.image.ImageEvidence;
import eu.ciechanowiec.airness.maven.image.ImageInventory;
import eu.ciechanowiec.airness.maven.image.ImageJudgement;
import eu.ciechanowiec.airness.maven.image.ImageLookups;
import eu.ciechanowiec.airness.maven.image.ImageRepair;
import eu.ciechanowiec.airness.maven.image.ImageSource;
import eu.ciechanowiec.airness.maven.image.ImageVerdict;
import eu.ciechanowiec.airness.maven.image.ModuleImages;
import eu.ciechanowiec.airness.maven.npm.HeldFindings;
import eu.ciechanowiec.airness.maven.npm.NpmEvidence;
import eu.ciechanowiec.airness.maven.report.evidence.OsvAdvisory;
import eu.ciechanowiec.airness.maven.report.evidence.OsvScan;
import eu.ciechanowiec.airness.maven.report.evidence.ReportModule;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.maven.project.MavenProject;

/**
 * The shipped-image half of one module's compliance evidence: what every image the {@code image} gate of a node
 * project built holds, and every image the closing step built from the Dockerfiles in the module's own base
 * directory, and how their findings are judged.
 *
 * <p>Every package an image holds is looked up in OSV and added to the aggregate SBOM. Where a finding is one a newer
 * release of the image's base could answer, the base and its releases are listed too: the release the base's tag
 * names today, when it is a rebuild of the one the Dockerfile pins, and the newest release of the same variant and
 * major version on Docker Hub. An image without findings asks for neither, so a project whose images are current pays
 * for one OSV query per image.
 *
 * @param documents the images' documents for the aggregate SBOM
 * @param system    the system findings as reported, with the accounts of the harness and the module's exceptions
 * @param own       what the module's own images hold, which no node project's allowlist answers for
 * @param language  the language and runtime findings of each node project's images, which the node project's allowlist
 *                  mitigates beside its npm findings
 * @param repairs   the repairs, each printed while a finding it answers is open
 * @param packages  every package the images hold, for the report's inventory
 * @param listers   the tools that listed the images, such as {@code Trivy 0.60.0}
 */
public record ImageReportInputs(
    List<JsonNode> documents, List<ReportAdvisory> system, Own own,
    HeldFindings language, List<ImageRepair> repairs, List<ReportImagePackage> packages,
    List<String> listers
) {

    public ImageReportInputs {
        documents = List.copyOf(documents);
        system = List.copyOf(system);
        repairs = List.copyOf(repairs);
        packages = List.copyOf(packages);
        listers = List.copyOf(listers);
    }

    /**
     * Reads and judges the images of every node project a module declares, and of its own base directory.
     *
     * @param project the module
     * @param lookups where the verdicts are read from
     * @return the evidence, empty for a module that built no image
     * @throws IllegalStateException when an image's list, its base or a release cannot be read, or an exception for a
     *                               system package excuses nothing
     */
    static ImageReportInputs read(MavenProject project, ImageLookups lookups) {
        List<Judged> judged = Stream.concat(
            NpmEvidence.of(project).stream().map(ImageSource::of), Stream.of(ImageSource.of(project))
        ).flatMap(
            source -> ImageEvidence.of(source).orElse(List.of()).stream()
                .map(evidence -> Judged.of(project.getId(), source, evidence, lookups))
        ).toList();
        judged.stream().map(Judged::awaiting).flatMap(Optional::stream).forEach(lookups.log());
        boolean listed = ImageEvidence.complete(
            ImageSource.of(project), !ModuleImages.dockerfiles(project).isEmpty()
        );
        Set<Path> unread = unread(NpmEvidence.of(project));
        return new ImageReportInputs(
            judged.stream().map(Judged::document).toList(), Stream.concat(
                judged.stream().flatMap(entry -> entry.verdict().system().stream()),
                PackageExceptions.system(project).apply(
                    judged.stream().flatMap(entry -> entry.verdict().overdue().stream()).toList(),
                    listed && unread.isEmpty()
                ).stream()
            ).toList(),
            new Own(
                judged.stream().filter(entry -> !entry.source().node())
                    .flatMap(entry -> entry.verdict().language().stream()).toList(), listed
            ),
            new HeldFindings(
                judged.stream().filter(entry -> entry.source().node()).collect(
                    Collectors.groupingBy(
                        entry -> entry.source().directory(), Collectors.flatMapping(
                            entry -> entry.verdict().language().stream(), Collectors.toList()
                        )
                    )
                ), unread
            ),
            judged.stream().flatMap(entry -> entry.verdict().repairs().stream()).toList(),
            judged.stream().flatMap(entry -> entry.packages().stream()).toList(),
            judged.stream().flatMap(entry -> entry.lister().stream()).distinct().sorted().toList()
        );
    }

    /**
     * Reads with the public OSV, the host's Docker client and Docker Hub.
     *
     * @param project the module
     * @param osv     the vulnerability database
     * @param log     where the findings of each image that await a fix are counted
     * @return the evidence
     */
    static ImageReportInputs read(MavenProject project, OsvScan osv, Consumer<String> log) {
        BaseReleases hub = new BaseReleases();
        return read(
            project,
            new ImageLookups(osv, DockerImages.system(), hub::newer, LocalDate.now(ZoneOffset.UTC), log)
        );
    }

    // The node projects not every image of which the image gate listed, as when it failed or never ran.
    private static Set<Path> unread(List<NpmEvidence> projects) {
        return projects.stream()
            .filter(node -> !ImageEvidence.complete(ImageSource.of(node), holdsDockerfile(node.directory())))
            .map(NpmEvidence::directory).collect(Collectors.toUnmodifiableSet());
    }

    /**
     * The repairs still needed once every finding of the module was mitigated as far as it can be.
     *
     * @param advisories every advisory of the module
     * @return the repairs that answer an open finding
     */
    List<String> needed(Collection<ReportAdvisory> advisories) {
        return this.repairs.stream().filter(repair -> repair.needed(advisories)).map(ImageRepair::text).distinct()
            .toList();
    }

    /**
     * The repairs every module's shipped images still need, as one verdict beside the report's own.
     *
     * @param modules the modules the report covers
     * @return the repairs, which fail the build while any is listed
     */
    public static Findings repairs(Collection<ReportModule> modules) {
        return new Findings(
            "Shipped images whose open vulnerabilities have a repair (make each change it names; upgrading packages"
                + " inside a Dockerfile is refused)",
            modules.stream().flatMap(module -> module.repairs().stream()).distinct().toList()
        );
    }

    /**
     * Why a report over these modules cannot be a final one on account of their images: a node project holds a
     * Dockerfile whose image the {@code image} gate never listed, or a module's base directory one whose image the
     * closing step never listed, as when the report is regenerated on its own.
     *
     * @param projects the modules the report covers
     * @return the qualifications
     */
    static List<String> qualifications(Collection<MavenProject> projects) {
        Stream<String> nodes = projects.stream().flatMap(project -> NpmEvidence.of(project).stream())
            .filter(node -> ImageEvidence.of(ImageSource.of(node)).isEmpty() && holdsDockerfile(node.directory()))
            .map(node -> unlisted(".".equals(node.key()) ? "the repository root" : node.key()));
        Stream<String> modules = projects.stream()
            .filter(
                project -> !ModuleImages.dockerfiles(project).isEmpty()
                    && ImageEvidence.of(ImageSource.of(project)).isEmpty()
            ).map(project -> unlisted("the base directory of " + project.getArtifactId()));
        return Stream.concat(nodes, modules).toList();
    }

    /**
     * Names an image for a reader: the Dockerfile that built it, beneath its node project, and the distribution it is
     * built on.
     *
     * @param key        the node project's key, {@code .} for the module itself
     * @param dockerfile the Dockerfile, relative to the node project
     * @param inventory  what the image holds
     * @return such as {@code web/Dockerfile, on Alpine 3.24.4}
     */
    static String image(String key, String dockerfile, ImageInventory inventory) {
        String path = ".".equals(key) ? dockerfile : key + '/' + dockerfile;
        return inventory.distribution().isEmpty() ? path
            : path + ", on " + inventory.distributionName() + ' ' + inventory.release();
    }

    /**
     * The tool that listed an image, as its document names it. CycloneDX 1.5 lists the tools that wrote a document
     * as components, and earlier versions as a plain list.
     *
     * @param sbom the image's document
     * @return such as {@code Trivy 0.60.0}, or empty when the document names no tool
     */
    static Optional<String> lister(JsonNode sbom) {
        JsonNode tools = sbom.path("metadata").path("tools");
        JsonNode listed = tools.isArray() ? tools : tools.path("components");
        return listed.valueStream().filter(tool -> !tool.path("name").asText().isBlank()).findFirst().map(
            tool -> (capitalized(tool.path("name").asText()) + ' ' + tool.path("version").asText()).strip()
        );
    }

    private static String capitalized(String name) {
        return name.substring(0, 1).toUpperCase(Locale.ROOT) + name.substring(1);
    }

    private static String unlisted(String place) {
        return "Container image not scanned: the image the Dockerfile in " + place + " builds isn't covered.";
    }

    // Whether a Dockerfile a commit would carry lies under the node project. Where Git cannot say, nothing is read,
    // and the report is not drafted on this account.
    private static boolean holdsDockerfile(Path directory) {
        return Repository.committableFiles(directory).orElse(List.of()).stream()
            .anyMatch(file -> ModuleImages.DOCKERFILE.matcher(String.valueOf(file.getFileName())).matches());
    }

    /**
     * What the images of a module's own Dockerfiles hold, which no node project's allowlist answers for.
     *
     * @param findings the language and runtime findings
     * @param listed   whether every image was listed, so the findings are all there are
     */
    public record Own(List<OsvAdvisory> findings, boolean listed) {

        public Own {
            findings = List.copyOf(findings);
        }
    }

    /**
     * One image judged: where it was listed, its name, its document, its verdict, and what it holds.
     *
     * @param source   where the image was listed
     * @param subject  its module and its name, for a reader
     * @param document the image's document for the aggregate SBOM
     * @param verdict  the verdict
     * @param packages every package the image holds
     * @param lister   the tool that listed the image, when its document names one
     */
    private record Judged(
        ImageSource source, String subject, JsonNode document, ImageVerdict verdict, List<ReportImagePackage> packages,
        Optional<String> lister
    ) {

        static Judged of(String module, ImageSource source, ImageEvidence evidence, ImageLookups lookups) {
            ImageInventory inventory = ImageInventory.of(evidence.sbom());
            String image = image(source.key(), evidence.dockerfile(), inventory);
            return new Judged(
                source, module + ' ' + image, ImageSbom.document(module, evidence, inventory),
                verdict(module, evidence, inventory, lookups), inventory.packages().stream().map(
                    entry -> new ReportImagePackage(image, entry.purl(), entry.alternatives(), entry.system())
                ).toList(), ImageReportInputs.lister(evidence.sbom())
            );
        }

        // The findings that fail nothing, which would otherwise be read only in the report.
        Optional<String> awaiting() {
            List<ReportAdvisory> waiting = this.verdict.system().stream().filter(ReportAdvisory::awaitingFix)
                .sorted(ReportAdvisory.TRIAGE).toList();
            return Optional.of(waiting).filter(advisories -> !advisories.isEmpty()).map(
                advisories -> "Awaiting a fix in the image of " + this.subject + ": "
                    + ReportCounts.vulnerabilities(advisories) + " accepted for now, as the compliance report explains"
            );
        }

        // The base and its releases are listed only for a finding a newer base could answer.
        private static ImageVerdict verdict(
            String module, ImageEvidence evidence, ImageInventory inventory, ImageLookups lookups
        ) {
            List<OsvAdvisory> findings = lookups.findings(inventory, evidence, module);
            if (findings.isEmpty()) {
                return ImageVerdict.none();
            }
            Optional<String> base = DockerfileBase.of(text(evidence.file()))
                .filter(reference -> reference.indexOf('$') < 0);
            Optional<ImageInventory> inBase = base.map(lookups.images()::packages).map(ImageInventory::of);
            ImageJudgement judgement = new ImageJudgement(module, evidence, inventory, base, inBase, lookups.today());
            List<ImageCandidate> candidates = judgement.answerable(findings).isEmpty() ? List.of()
                : base.stream().flatMap(lookups::candidates)
                    .map(reference -> lookups.candidate(reference, evidence, module)).toList();
            return judgement.judge(findings, candidates);
        }

        private static String text(Path dockerfile) {
            try {
                return Files.readString(dockerfile);
            } catch (IOException exception) {
                throw new UncheckedIOException(
                    "The Dockerfile an image was built from cannot be read: " + dockerfile, exception
                );
            }
        }
    }
}
