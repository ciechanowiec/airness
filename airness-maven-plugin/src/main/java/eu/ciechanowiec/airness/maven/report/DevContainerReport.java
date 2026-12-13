package eu.ciechanowiec.airness.maven.report;

import com.fasterxml.jackson.databind.ObjectMapper;
import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.report.PackageSuppressions;
import eu.ciechanowiec.airness.governance.report.ReportAdvisory;
import eu.ciechanowiec.airness.governance.report.SuppressionEntry;
import eu.ciechanowiec.airness.maven.image.DevContainer;
import eu.ciechanowiec.airness.maven.report.evidence.OsvAdvisory;
import eu.ciechanowiec.airness.maven.report.evidence.OsvScan;
import eu.ciechanowiec.airness.maven.report.evidence.ReportModule;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * The dev container's part of the closing step of Extended verification: its findings, which join the compliance
 * report beside the modules' own, and the verdicts that name what answers them.
 *
 * <p>The dev container is judged once for the repository, from the list of its packages this Airness release
 * carries, and only where the repository's dev container configuration names the image that list was made from. A
 * repository that has taken the dev container over builds another image, which the list does not describe.
 *
 * @param advisories the dev container's findings, judged
 * @param findings   the open findings with their remedy, and the entries that excuse nothing
 */
public record DevContainerReport(List<ReportAdvisory> advisories, List<Findings> findings) {

    /**
     * The suppression document whose entries may excuse a finding of the dev container, at the repository root.
     */
    public static final String DOCUMENT = ".airness/dependency-check-suppressions.xml";

    private static final String ENTRY = "or record an entry naming the advisory and, as packageUrl, the package's URL"
        + " in " + DOCUMENT + " at the repository root, with the notes every entry carries";

    public DevContainerReport {
        advisories = List.copyOf(advisories);
        findings = List.copyOf(findings);
    }

    /**
     * Judges the dev container of a repository with the dev container this release ships and the public OSV.
     *
     * @param root the repository root
     * @param self whether the repository is Airness itself
     * @param log  where a dev container left unjudged is reported
     * @return the dev container's part
     */
    public static DevContainerReport read(Path root, boolean self, Consumer<String> log) {
        return read(
            root, self, new Sources(DevContainer.shipped(), OsvScan.of(OsvScan.PUBLIC), LocalDate.now(ZoneOffset.UTC)),
            log
        );
    }

    /**
     * Judges the dev container of a repository.
     *
     * @param root    the repository root
     * @param self    whether the repository is Airness itself, which answers a finding with a release
     * @param sources the dev container this Airness release ships and where its findings are read from
     * @param log     where a dev container left unjudged is reported
     * @return the dev container's part, empty when the repository runs another dev container or none
     */
    static DevContainerReport read(Path root, boolean self, Sources sources, Consumer<String> log) {
        DevContainer container = sources.container();
        Optional<String> unjudged = unjudged(configured(root), container.image());
        if (unjudged.isPresent()) {
            log.accept(unjudged.orElseThrow());
            return new DevContainerReport(List.of(), List.of());
        }
        Path document = root.resolve(DOCUMENT);
        List<SuppressionEntry> entries = Files.isRegularFile(document) ? new PackageSuppressions(document).entries()
            : List.of();
        List<OsvAdvisory> findings = container.findings(sources.osv());
        List<ReportAdvisory> judged = container.judged(findings, entries, sources.today());
        String remedy = self
            ? "move the snapshot and the toolchain with mvn airness:toolchain-refresh, list the image again with"
                + " mvn airness:devcontainer-inventory and release Airness, " + ENTRY
            : "upgrade Airness to a release whose dev container holds the fix, " + ENTRY;
        return new DevContainerReport(
            judged, List.of(
                new Findings(
                    "Dev container packages with an open vulnerability (" + remedy + ")",
                    judged.stream().filter(ReportAdvisory::open)
                        .map(advisory -> advisory.identity() + " in " + advisory.artifact()).distinct().toList()
                ),
                new Findings(
                    "Entries of " + DOCUMENT + " that name a dev container package and excuse none of its findings"
                        + " (remove each)",
                    container.unused(findings, entries)
                ),
                new Findings(
                    "Entries Airness recorded for its dev container that excuse none of its findings (remove each from"
                        + " airness-assets/src/main/resources/" + DevContainer.ASSESSED + ")",
                    self ? container.stale(findings) : List.of()
                )
            )
        );
    }

    /**
     * The modules' evidence with the dev container's findings joined to the first module's, so the report counts
     * them once.
     *
     * @param modules the modules' evidence
     * @return the evidence the report is written from
     */
    public List<ReportModule> joined(List<ReportModule> modules) {
        if (modules.isEmpty() || this.advisories.isEmpty()) {
            return modules;
        }
        ReportModule first = modules.getFirst();
        List<ReportModule> joined = new ArrayList<>(modules);
        joined.set(
            0, new ReportModule(
                first.coordinate(), first.packages(),
                Stream.concat(first.advisories().stream(), this.advisories.stream()).toList(), first.evidence(),
                first.repairs(), first.images()
            )
        );
        return List.copyOf(joined);
    }

    // Why the dev container is not judged: the repository configures none, or another image than Airness lists.
    private static Optional<String> unjudged(Optional<String> configured, String listed) {
        return configured.map(
            image -> image.equals(listed) ? ""
                : DevContainer.CONFIGURATION + " names " + image + ", not the image " + listed
                    + " Airness lists; its packages are not looked up"
        ).or(
            () -> Optional.of(
                "The repository has no " + DevContainer.CONFIGURATION + "; no dev container packages are looked up"
            )
        ).filter(reason -> !reason.isEmpty());
    }

    private static Optional<String> configured(Path root) {
        Path configuration = root.resolve(DevContainer.CONFIGURATION);
        if (!Files.isRegularFile(configuration)) {
            return Optional.empty();
        }
        try {
            return Optional.of(new ObjectMapper().readTree(configuration.toFile()).path("image").asText())
                .filter(image -> !image.isEmpty());
        } catch (IOException exception) {
            throw new UncheckedIOException(
                "The dev container configuration cannot be read: " + configuration, exception
            );
        }
    }

    /**
     * The dev container and where its findings are read from.
     *
     * @param container the dev container this Airness release ships
     * @param osv       the vulnerability database
     * @param today     the date the harness records its accounts on
     */
    public record Sources(DevContainer container, OsvScan osv, LocalDate today) {
    }
}
