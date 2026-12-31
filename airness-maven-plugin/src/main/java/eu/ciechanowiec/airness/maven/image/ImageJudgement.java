package eu.ciechanowiec.airness.maven.image;

import eu.ciechanowiec.airness.governance.report.FixDeadline;
import eu.ciechanowiec.airness.governance.report.ReportAdvisory;
import eu.ciechanowiec.airness.governance.report.ReportMitigation;
import eu.ciechanowiec.airness.governance.report.SuppressionEntry;
import eu.ciechanowiec.airness.maven.report.evidence.OsvAdvisory;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Judges the findings of one shipped image by where each package came from and by what a newer base would change.
 *
 * <p>A system package the base holds is answered by a newer release of the base, and by nothing else: the image's
 * own build may not upgrade it. So its finding fails only once a newer release of the base ships the fix, and the
 * failure names that release. Until then the finding is reported with the harness's own account of why it does not
 * fail, which is either that the distribution has published no fixed version or that no release of the base carries
 * the one it published. A severe one of the latter is accepted only until its {@link FixDeadline}, and then fails with
 * the ways out that are left: another base, an image without the package, or a recorded exception. A system package
 * the image's build installed itself fails once its distribution publishes a fixed version, which the build then
 * installs by raising the version it pins. A language package the base holds is open like any other, and its repair is
 * a newer base that drops it or, failing that, removing it or recording the project's own mitigation.
 *
 * @param module   the module whose node project holds the Dockerfile
 * @param evidence the image the Dockerfile built
 * @param image    what the image holds
 * @param base     the base the last stage ships on, empty when it starts from {@code scratch} or cannot be read
 * @param inBase   what the base holds, empty without a base
 * @param today    the date the harness records its accounts on and holds the time limit of a finding to
 */
public record ImageJudgement(
    String module, ImageEvidence evidence, ImageInventory image, Optional<String> base,
    Optional<ImageInventory> inBase, LocalDate today
) {

    /**
     * The findings a newer release of the base could answer: those of packages the base itself holds, a system one
     * only once its distribution has published a fixed version. Releases are looked up only for these.
     *
     * @param findings every finding of the image
     * @return the findings a newer base could answer
     */
    public List<OsvAdvisory> answerable(List<OsvAdvisory> findings) {
        return findings.stream().filter(this::fromBase)
            .filter(finding -> finding.fixed() || !this.held(finding).system()).toList();
    }

    /**
     * Judges every finding of the image against the releases of its base that were listed. A finding any of them
     * answers
     * is open, and never one an exception can excuse.
     *
     * @param findings   every finding of the image
     * @param candidates the newer releases of the base, in the order they are preferred on a tie
     * @return the system findings as reported, those the module's recorded exceptions can still excuse, the language
     *         findings for the node project's allowlist, and the repairs
     */
    public ImageVerdict judge(List<OsvAdvisory> findings, List<ImageCandidate> candidates) {
        Map<ImageCandidate, Set<OsvAdvisory>> releases = AnsweringReleases.of(
            this.answerable(findings), candidates, (candidate, finding) -> candidate.answers(
                this.held(finding), finding
            )
        );
        Set<OsvAdvisory> answered = releases.values().stream().flatMap(Set::stream)
            .collect(Collectors.toUnmodifiableSet());
        Map<Boolean, List<OsvAdvisory>> kinds = findings.stream()
            .collect(Collectors.partitioningBy(finding -> this.held(finding).system()));
        Map<Boolean, List<OsvAdvisory>> system = kinds.getOrDefault(true, List.of()).stream()
            .collect(Collectors.partitioningBy(finding -> this.overdue(finding, answered)));
        List<OsvAdvisory> overdue = system.getOrDefault(true, List.of());
        List<ImageRepair> repairs = new ArrayList<>(this.newerBase(releases));
        repairs.addAll(this.installed(findings));
        repairs.addAll(this.waited(overdue));
        List<OsvAdvisory> language = kinds.getOrDefault(false, List.of());
        repairs.addAll(this.unanswered(language, answered));
        List<ReportAdvisory> reported = system.getOrDefault(false, List.of()).stream()
            .map(finding -> this.system(finding, answered.contains(finding))).toList();
        return new ImageVerdict(reported, overdue, language, repairs);
    }

    // A fixed finding of the base no release answers, which waited for one as long as the build accepts it.
    private boolean overdue(OsvAdvisory finding, Set<OsvAdvisory> answered) {
        return finding.fixed() && this.fromBase(finding) && !answered.contains(finding)
            && deadline(finding).filter(this.today::isAfter).isPresent();
    }

    private ReportAdvisory system(OsvAdvisory finding, boolean answered) {
        if (!finding.fixed()) {
            return this.unfixed(finding);
        }
        return !this.fromBase(finding) || answered ? finding.advisory() : this.awaiting(finding);
    }

    // A fixed finding of the base that no listed release answers waits for a release that does.
    private ReportAdvisory awaiting(OsvAdvisory finding) {
        String pinned = this.base.orElseThrow();
        return this.accounted(
            finding, this.image.distributionName() + " has published a fixed version of " + this.held(finding).source()
                + ", but no newer release of " + pinned + " ships it yet, and the image's own build may not upgrade"
                + " what its base holds.",
            "The check fails once a newer release of " + pinned + " ships the fixed version, and names that release"
                + " as the repair." + this.limit(finding, "It")
        );
    }

    private static Optional<LocalDate> deadline(OsvAdvisory finding) {
        return FixDeadline.of(finding.advisory().level(), finding.published());
    }

    // What the account of a finding of the base adds when the finding has a time limit: from when the check fails
    // without a release that ships the fix.
    private String limit(OsvAdvisory finding, String failing) {
        return deadline(finding).map(
            last -> ' ' + failing + (this.today.isAfter(last) ? " also fails at once without such a release"
                : " also fails without such a release after " + last)
                + ", because no vulnerability that is " + FixDeadline.SEVERITIES + " is accepted for longer than "
                + FixDeadline.DAYS + " days after it became public once its fix is published."
        ).orElse("");
    }

    // A finding the distribution has not fixed waits for the distribution, and then for the base or the build's pin.
    private ReportAdvisory unfixed(OsvAdvisory finding) {
        String distribution = this.image.distributionName();
        String plan = this.fromBase(finding)
            ? "The check fails once " + distribution + " publishes a fixed version and a newer release of "
                + this.base.orElseThrow() + " ships it, and names that release as the repair."
                + this.limit(finding, "Once the fixed version is published, it")
            : "The check fails once " + distribution + " publishes a fixed version, which "
                + this.evidence.dockerfile() + " then installs by raising the version it pins.";
        return this.accounted(
            finding, distribution + " has published no fixed version of " + this.held(finding).source()
                + ", so no image built on it can ship one.", plan
        );
    }

    private ReportAdvisory accounted(OsvAdvisory finding, String reason, String plan) {
        ReportAdvisory advisory = finding.advisory();
        return new ReportAdvisory(
            advisory.identity(), advisory.severity(), advisory.artifact(), advisory.modules(), advisory.description(),
            Optional.of(new ReportMitigation(reason, plan, this.today.toString(), ReportMitigation.Kind.AWAITING_FIX)),
            advisory.aliases()
        );
    }

    // One repair, since one FROM line takes one release: the release that answers the most, and what another answers.
    private List<ImageRepair> newerBase(Map<ImageCandidate, Set<OsvAdvisory>> releases) {
        String others = releases.entrySet().stream().skip(1).map(
            other -> " It leaves " + identities(other.getValue()) + ", whose fix " + other.getKey().reference()
                + " ships instead."
        ).collect(Collectors.joining());
        return releases.entrySet().stream().limit(1).map(
            first -> new ImageRepair(
                this.subject() + ": replace FROM " + this.base.orElseThrow() + " with FROM "
                    + first.getKey().reference() + ", which ships the fix for " + identities(first.getValue()) + '.'
                    + others + " Upgrading packages inside the Dockerfile is refused; a newer release of the base is"
                    + " the repair.",
                keys(releases.values().stream().flatMap(Set::stream))
            )
        ).toList();
    }

    // One repair per package the image's own build installed whose distribution has published a fixed version.
    private List<ImageRepair> installed(List<OsvAdvisory> findings) {
        Map<ImagePackage, List<OsvAdvisory>> packages = findings.stream()
            .filter(finding -> this.held(finding).system() && finding.fixed() && !this.fromBase(finding))
            .collect(Collectors.groupingBy(this::held, LinkedHashMap::new, Collectors.toList()));
        return packages.entrySet().stream().map(
            entry -> new ImageRepair(
                this.subject() + ": " + entry.getKey().name() + ' ' + entry.getKey().version()
                    + ", which the Dockerfile installs itself, has a fixed version in " + this.image.distributionName()
                    + " for " + identities(entry.getValue()) + "; raise the version its install line pins.",
                keys(entry.getValue().stream())
            )
        ).toList();
    }

    // One repair per package of the base whose fix no release shipped in time.
    private List<ImageRepair> waited(List<OsvAdvisory> overdue) {
        Map<ImagePackage, List<OsvAdvisory>> packages = overdue.stream()
            .collect(Collectors.groupingBy(this::held, LinkedHashMap::new, Collectors.toList()));
        return packages.entrySet().stream().map(
            entry -> new ImageRepair(
                this.subject() + ": " + entry.getKey().name() + ' ' + entry.getKey().version()
                    + " comes with the base image " + this.base.orElseThrow() + ", and no release of it ships the fix "
                    + this.image.distributionName() + " has published for " + identities(entry.getValue())
                    + ", public for more than " + FixDeadline.DAYS
                    + " days; build FROM another base image that ships the fix or doesn't hold the"
                    + " package, remove the package from the final stage if the image does"
                    + " not use it, or record why it cannot be exploited in the module's Dependency-Check suppression"
                    + " document, in an entry with an until date at most 90 days ahead that names the packageUrl "
                    + SuppressionEntry.unqualified(entry.getKey().purl()) + '.',
                keys(entry.getValue().stream())
            )
        ).toList();
    }

    // One repair per language package of the base that no listed release of the base drops or fixes.
    private List<ImageRepair> unanswered(List<OsvAdvisory> language, Set<OsvAdvisory> answered) {
        Map<ImagePackage, List<OsvAdvisory>> packages = language.stream()
            .filter(finding -> this.fromBase(finding) && !answered.contains(finding))
            .collect(Collectors.groupingBy(this::held, LinkedHashMap::new, Collectors.toList()));
        return packages.entrySet().stream().map(
            entry -> new ImageRepair(
                this.subject() + ": " + entry.getKey().purl() + " comes with the base image " + this.base.orElseThrow()
                    + ", and no newer release of it ships the fix for " + identities(entry.getValue())
                    + "; remove it from the final stage if the image does not use it, or record why it cannot be"
                    + " exploited: for an npm package or a runtime of a node project's image in"
                    + " airness.vulnerabilityAllowlist, and for a runtime of the module's own image in its"
                    + " Dependency-Check suppression document.",
                keys(entry.getValue().stream())
            )
        ).toList();
    }

    private boolean fromBase(OsvAdvisory finding) {
        return this.inBase.flatMap(held -> held.held(finding.advisory().artifact())).isPresent();
    }

    private ImagePackage held(OsvAdvisory finding) {
        return this.image.held(finding.advisory().artifact()).orElseThrow(
            () -> new IllegalStateException(
                "A finding names " + finding.advisory().artifact() + ", which "
                    + this.evidence.dockerfile() + "'s image does not hold"
            )
        );
    }

    private String subject() {
        return this.module + ' ' + this.evidence.dockerfile();
    }

    private static String identities(Collection<OsvAdvisory> findings) {
        return findings.stream().map(finding -> finding.advisory().identity()).distinct().sorted()
            .collect(Collectors.joining(", "));
    }

    private static Set<String> keys(Stream<OsvAdvisory> findings) {
        return findings.map(finding -> finding.advisory().key()).collect(Collectors.toUnmodifiableSet());
    }
}
