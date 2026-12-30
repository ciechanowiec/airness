package eu.ciechanowiec.airness.maven.npm;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.report.ReportAdvisory;
import eu.ciechanowiec.airness.maven.report.evidence.OsvAdvisory;
import eu.ciechanowiec.airness.maven.report.evidence.OsvQuery;
import eu.ciechanowiec.airness.maven.report.evidence.OsvScan;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The known vulnerabilities of the npm packages the node projects of one module resolve, each under the project that
 * resolves the package, and of the Node.js and pnpm the toolchain runs every one of those projects with.
 *
 * @param advisories the advisories of each node project
 */
record NpmVulnerabilities(Map<NpmEvidence, List<OsvAdvisory>> advisories) {

    private static final String HEADLINE
        = "Known vulnerabilities of npm packages and of the toolchain's Node.js and pnpm (move to a version that fixes"
            + " each, which for the toolchain is an Airness release that pins one, or record in"
            + " airness.vulnerabilityAllowlist why it cannot be exploited, naming the toolchain's as toolchain/node or"
            + " toolchain/pnpm)";

    /**
     * Copies the advisories, so they cannot change after they were read.
     *
     * @param advisories the advisories of each node project
     */
    NpmVulnerabilities {
        advisories = Map.copyOf(advisories);
    }

    /**
     * Looks up every package the inventories of the node projects list and the toolchain that runs them, asking about
     * each once. A carried package that states no version is no release to ask about. A finding of the toolchain is one
     * of every node project, since each records its own exceptions.
     *
     * @param evidence the evidence of the node projects
     * @param osv      the vulnerability database
     * @param module   the module that declares them
     * @return the advisories of each node project
     * @throws IllegalStateException when an inventory or the database cannot be read
     */
    static NpmVulnerabilities of(Collection<NpmEvidence> evidence, OsvScan osv, String module) {
        Map<NpmEvidence, Set<String>> packages = evidence.stream().collect(
            Collectors.toUnmodifiableMap(
                Function.identity(),
                entry -> entry.packages().stream().filter(NpmPackage::released).map(NpmPackage::purl)
                    .collect(Collectors.toUnmodifiableSet())
            )
        );
        List<OsvQuery> toolchain = NodeToolchain.pinned().queries();
        Set<String> tools = toolchain.stream().map(OsvQuery::artifact).collect(Collectors.toUnmodifiableSet());
        Stream<OsvQuery> resolved = packages.values().stream().flatMap(Set::stream).distinct().sorted()
            .map(OsvQuery::purl);
        List<OsvAdvisory> found = osv.findingsOf(
            Stream.concat(resolved, toolchain.stream()).toList(), module
        );
        return new NpmVulnerabilities(
            packages.entrySet().stream().collect(
                Collectors.toUnmodifiableMap(
                    Map.Entry::getKey,
                    entry -> found.stream().filter(
                        finding -> Stream.of(entry.getValue(), tools)
                            .anyMatch(held -> held.contains(finding.advisory().artifact()))
                    ).toList()
                )
            )
        );
    }

    /**
     * The advisories of one node project.
     *
     * @param entry the evidence of the node project
     * @return its advisories, most severe first
     */
    List<OsvAdvisory> of(NpmEvidence entry) {
        return this.advisories.getOrDefault(entry, List.of());
    }

    /**
     * Every advisory no exception of its node project covers.
     *
     * <p>An exception that covers nothing is not named here. It may cover a package only a container image holds,
     * which no image has been built to show yet, so the compliance report judges that once every image is listed.
     *
     * @return the single verdict
     */
    List<Findings> findings() {
        return List.of(
            new Findings(
                HEADLINE, this.advisories.entrySet().stream().flatMap(entry -> open(entry.getKey(), entry.getValue()))
                    .sorted().toList()
            )
        );
    }

    private static Stream<String> open(NpmEvidence entry, List<OsvAdvisory> found) {
        return NpmMitigations.read(entry.directory()).mitigated(found).stream().filter(ReportAdvisory::open).map(
            advisory -> "%s: %s: %s (%s): %s".formatted(
                entry.subject(), advisory.artifact(), advisory.identity(), advisory.severity(), advisory.description()
            )
        );
    }
}
