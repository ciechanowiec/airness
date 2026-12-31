package eu.ciechanowiec.airness.maven.report;

import com.fasterxml.jackson.databind.ObjectMapper;
import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.report.ReportAdvisory;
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
 * The dev container's part of the closing step of Extended verification: its findings, which join the software
 * report beside the modules' own, and the verdicts that name what answers them.
 *
 * <p>The dev container is judged only in the Airness repository, which moves its snapshot of the Ubuntu archive when a
 * finding has a fix, from the list of its packages this build carries, and only while the dev container
 * configuration names the image that list was made from. A governed repository's build only builds and checks the
 * repository in it and ships none of its packages, so it is not judged there.
 *
 * @param advisories the dev container's findings, judged
 * @param findings   the open findings with their remedy, and the entries that excuse nothing
 */
public record DevContainerReport(List<ReportAdvisory> advisories, List<Findings> findings) {

    private static final String ASSESSED = "airness-assets/src/main/resources/" + DevContainer.ASSESSED;

    public DevContainerReport {
        advisories = List.copyOf(advisories);
        findings = List.copyOf(findings);
    }

    /**
     * Judges the dev container of a repository with the dev container this release ships and the public OSV.
     *
     * @param root the repository root
     * @param self whether the repository is Airness itself, the only one whose dev container is judged
     * @param log  where a dev container left unjudged is reported
     * @return the dev container's part, empty outside the Airness repository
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
     * @param self    whether the repository is Airness itself, the only one whose dev container is judged
     * @param sources the dev container this build carries and where its findings are read from
     * @param log     where a dev container left unjudged is reported
     * @return the dev container's part, empty outside the Airness repository and when the configuration names
     *         another image than the list
     */
    static DevContainerReport read(Path root, boolean self, Sources sources, Consumer<String> log) {
        DevContainer container = sources.container();
        Optional<String> unjudged = self ? unjudged(configured(root), container.image()) : Optional.empty();
        if (!self || unjudged.isPresent()) {
            unjudged.ifPresent(log);
            return new DevContainerReport(List.of(), List.of());
        }
        List<OsvAdvisory> findings = container.findings(sources.osv());
        List<ReportAdvisory> judged = container.judged(findings, sources.today());
        return new DevContainerReport(
            judged, List.of(
                new Findings(
                    "Dev container packages with an open vulnerability (move the snapshot and the toolchain with mvn"
                        + " airness:toolchain-refresh and list the image again with mvn"
                        + " airness:devcontainer-inventory, or record an entry naming the advisory and, as packageUrl,"
                        + " the package's URL in " + ASSESSED + ", with the notes every entry carries)",
                    judged.stream().filter(ReportAdvisory::open)
                        .map(advisory -> advisory.identity() + " in " + advisory.artifact()).distinct().toList()
                ),
                new Findings(
                    "Entries Airness recorded for its dev container that excuse none of its findings (remove each from "
                        + ASSESSED + ")",
                    container.stale(findings)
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
                first.repairs(), first.images(), first.shipped()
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
