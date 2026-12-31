package eu.ciechanowiec.airness.maven.npm;

import com.fasterxml.jackson.databind.JsonNode;
import eu.ciechanowiec.airness.governance.report.ReportAdvisory;
import eu.ciechanowiec.airness.governance.report.ReportPackage;
import eu.ciechanowiec.airness.governance.report.ReportUse;
import eu.ciechanowiec.airness.governance.software.AsciiDocText;
import eu.ciechanowiec.airness.maven.report.evidence.OsvAdvisory;
import eu.ciechanowiec.airness.maven.report.evidence.OsvScan;
import eu.ciechanowiec.airness.maven.report.evidence.ReportGraph;
import eu.ciechanowiec.airness.maven.report.evidence.ReportJson;
import eu.ciechanowiec.airness.maven.report.evidence.ReportLicenses;
import eu.ciechanowiec.airness.maven.report.evidence.SpdxLicenses;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import org.apache.maven.project.MavenProject;

/**
 * The npm half of one module's report evidence, read beside its Maven half.
 *
 * <p>Every declared node project contributes its packages to the license inventory, judged by the same
 * allowlist as a Maven artifact, and its CycloneDX document to the aggregate SBOM, which the closing step
 * merges with the Maven one. A package a workspace member reaches through its dependencies or optional dependencies
 * is a production one, whose license files the report reproduces, and any other a development one. A package limited
 * to other platforms is in the document but not in the license inventory, because this host did not install it and
 * so read no license for it. Its license is judged where it installs. The Node and pnpm that ran the gates are listed
 * as the build tools they are.
 *
 * @param packages   the npm packages and the toolchain, as report packages
 * @param graph      the edges from the module to each node project's root
 * @param documents  the npm CycloneDX documents, encoded as one JSON array
 * @param advisories the known vulnerabilities OSV lists for the npm packages
 */
public record NpmReportInputs(
    List<ReportPackage> packages, Map<String, List<String>> graph, String documents, List<ReportAdvisory> advisories
) {

    /**
     * The evidence key under which a module carries its npm documents.
     */
    public static final String DOCUMENTS = "npm SBOM";

    private static final AsciiDocText CODE = new AsciiDocText();
    private static final String DIRECT = "Direct";
    private static final String TRANSITIVE = "Transitive";

    /**
     * Copies every collection, so the evidence cannot change after it was read.
     *
     * @param packages   the npm packages and the toolchain
     * @param graph      the module edges
     * @param documents  the encoded documents
     * @param advisories the npm advisories
     */
    public NpmReportInputs {
        packages = List.copyOf(packages);
        graph = Map.copyOf(graph);
        advisories = List.copyOf(advisories);
    }

    /**
     * Reads the npm evidence of every node project a module declares.
     *
     * @param project the module
     * @param started when this Maven invocation started, which every document must postdate
     * @param osv     the vulnerability database every resolved npm package is looked up in
     * @return the evidence, empty for a module that declares no node project
     * @throws IllegalStateException when a node project's inventory or SBOM is missing, malformed or stale, or
     *                               the vulnerability database cannot be read
     */
    public static NpmReportInputs read(MavenProject project, Instant started, OsvScan osv) {
        return read(project, started, osv, new HeldFindings(Map.of(), Set.of()));
    }

    /**
     * Reads the npm evidence of every node project a module declares, mitigating the language packages its images
     * hold beside its npm packages, since the node project's allowlist answers for both.
     *
     * @param project the module
     * @param started when this Maven invocation started, which every document must postdate
     * @param osv     the vulnerability database every resolved npm package is looked up in
     * @param images  the findings of what each node project's images hold
     * @return the evidence, empty for a module that declares no node project
     * @throws IllegalStateException when a node project's inventory or SBOM is missing, malformed or stale, or
     *                               the vulnerability database cannot be read
     */
    public static NpmReportInputs read(
        MavenProject project, Instant started, OsvScan osv, HeldFindings images
    ) {
        List<NpmEvidence> evidence = NpmEvidence.of(project);
        if (evidence.isEmpty()) {
            return new NpmReportInputs(List.of(), Map.of(), "[]", List.of());
        }
        List<JsonNode> documents = evidence.stream().map(entry -> current(entry, started)).toList();
        List<String> roots = documents.stream()
            .map(document -> document.path("metadata").path("component").path("bom-ref").asText())
            .filter(root -> !root.isEmpty()).distinct().sorted().toList();
        List<ReportPackage> packages = Stream.concat(
            evidence.stream().flatMap(entry -> entry.packages().stream()).filter(NpmPackage::installed)
                .map(entry -> npm(entry, project.getId())),
            NodeToolchain.pinned().packages(project.getId()).stream()
        ).toList();
        return new NpmReportInputs(
            packages, roots.isEmpty() ? Map.of() : Map.of(project.getId(), roots), ReportJson.encode(documents),
            advisories(evidence, osv, images)
        );
    }

    private static List<ReportAdvisory> advisories(
        List<NpmEvidence> evidence, OsvScan osv, HeldFindings images
    ) {
        NpmVulnerabilities found = NpmVulnerabilities.of(evidence, osv);
        return evidence.stream().flatMap(
            entry -> judged(
                entry.directory(), Stream.concat(
                    found.of(entry).stream(), images.of(entry.directory()).stream()
                ).toList(), images.listed(entry.directory())
            ).stream()
        ).toList();
    }

    // An entry that excuses nothing is refused only once every image was listed, since it may name what one holds.
    private static List<ReportAdvisory> judged(Path directory, List<OsvAdvisory> findings, boolean listed) {
        NpmMitigations declared = NpmMitigations.read(directory);
        return listed ? declared.apply(findings) : declared.mitigated(findings);
    }

    /**
     * Appends the npm half to a module's packages.
     *
     * @param packages the Maven packages
     * @return the module's packages followed by these
     */
    public List<ReportPackage> packages(List<ReportPackage> packages) {
        return Stream.concat(packages.stream(), this.packages.stream()).toList();
    }

    /**
     * Merges these edges into a module's graph.
     *
     * @param graph the Maven graph
     * @return the union of both graphs
     */
    public Map<String, List<String>> graph(Map<String, List<String>> graph) {
        return Stream.concat(graph.entrySet().stream(), this.graph.entrySet().stream()).collect(
            Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue, ReportGraph::union)
        );
    }

    // A package a workspace member reaches through its dependencies ships with the product, and its license files
    // are reproduced. One only development dependencies reach does not ship.
    private static ReportPackage npm(NpmPackage entry, String module) {
        return new ReportPackage(
            entry.purl(), SpdxLicenses.alternatives(entry.license()), List.of(
                new ReportUse(
                    module, entry.production() ? ReportUse.PRODUCTION : ReportUse.DEVELOPMENT,
                    entry.direct() ? DIRECT : TRANSITIVE
                )
            ), entry.production() ? entry.notices() : Map.of()
        );
    }

    @SneakyThrows
    private static JsonNode current(NpmEvidence entry, Instant started) {
        JsonNode document = entry.sbom();
        ReportLicenses.current(
            Files.getLastModifiedTime(entry.results().resolve(NpmEvidence.SBOM), LinkOption.NOFOLLOW_LINKS)
                .toInstant().toString(),
            started
        );
        return document;
    }

    /**
     * Why a report over these modules cannot be a final one on account of their npm evidence.
     *
     * <p>A node project whose {@code wiring} gate failed, which only a report-only build gets past, wrote its
     * inventory from a harness nothing vouched for. A Next.js application no production build answered for ships
     * packages its dependencies carry that nothing listed.
     *
     * @param projects the modules the report covers
     * @return the qualifications, empty when no module declares a node project
     */
    public static List<String> qualifications(Collection<MavenProject> projects) {
        List<NpmEvidence> evidence = projects.stream().flatMap(project -> NpmEvidence.of(project).stream()).toList();
        Stream<String> unwired = evidence.stream().filter(NpmEvidence::wiringFailed).map(
            entry -> "The setup of the checks for the npm packages of " + place(entry)
                + " has an error, so the components listed for it can be incomplete."
        );
        Stream<String> pending = evidence.stream().filter(NpmReportInputs::pending).map(
            entry -> "The build of " + place(entry)
                + " didn't finish, so its bundled components are missing."
        );
        return Stream.concat(unwired, pending).toList();
    }

    // A reader knows a module by its name, not by its coordinates.
    private static String place(NpmEvidence entry) {
        String module = "the module " + CODE.code(entry.module().split(":", -1)[1]);
        return ".".equals(entry.key()) ? module : CODE.code(entry.key()) + " in " + module;
    }

    // A project without current evidence is refused where the report reads it, so it is no matter of this one.
    private static boolean pending(NpmEvidence entry) {
        return Files.isRegularFile(entry.results().resolve(CarriedPackages.FILE))
            && !entry.carried().pending().isEmpty();
    }
}
