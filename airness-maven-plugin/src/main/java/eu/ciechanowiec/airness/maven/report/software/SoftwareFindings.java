package eu.ciechanowiec.airness.maven.report.software;

import eu.ciechanowiec.airness.governance.report.ReportAdvisory;
import eu.ciechanowiec.airness.governance.report.ReportMitigation;
import eu.ciechanowiec.airness.governance.report.ReportSeverity;
import eu.ciechanowiec.airness.governance.software.SoftwareComponent;
import eu.ciechanowiec.airness.governance.software.SoftwareFinding;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Reads the advisories of the scanners as the vulnerabilities of the report: one for each identifier and status, with
 * the components that share a recorded reason together.
 *
 * @param references the references of the components, by what a scanner's reference has in common with them
 * @param today      the day a finding without a recorded date gets
 */
record SoftwareFindings(Map<String, List<String>> references, LocalDate today) {

    private static final String PURL = "pkg:";
    private static final String CVE = "CVE-";
    private static final Map<String, String> DATABASES = Map.of(
        CVE, "https://nvd.nist.gov/vuln/detail/", "GHSA-", "https://github.com/advisories/"
    );
    private static final Pattern NUMBER = Pattern.compile("[\\w.:-]+");
    private static final String OSV = "https://osv.dev/vulnerability/";
    private static final Comparator<ReportSeverity> SEVERITY = Comparator
        .comparing((ReportSeverity severity) -> severity == ReportSeverity.UNRATED)
        .thenComparing(Comparator.naturalOrder());

    SoftwareFindings {
        references = Map.copyOf(references);
    }

    static SoftwareFindings of(Collection<SoftwareComponent> components, LocalDate today) {
        return new SoftwareFindings(
            components.stream().collect(
                Collectors.groupingBy(
                    component -> ComponentNames.of(component.reference()).key(),
                    Collectors.mapping(SoftwareComponent::reference, Collectors.toUnmodifiableList())
                )
            ), today
        );
    }

    /**
     * Reads the advisories.
     *
     * @param advisories the advisories
     * @return the vulnerabilities, the most severe first and those without a severity last
     */
    List<SoftwareFinding> read(Collection<ReportAdvisory> advisories) {
        Map<String, List<ReportAdvisory>> grouped = advisories.stream().collect(
            Collectors.groupingBy(
                advisory -> status(advisory).key() + identity(advisory), LinkedHashMap::new, Collectors.toList()
            )
        );
        return grouped.values().stream().map(this::finding)
            .sorted(Comparator.comparing(SoftwareFinding::severity, SEVERITY).thenComparing(SoftwareFinding::identity))
            .toList();
    }

    private SoftwareFinding finding(List<ReportAdvisory> advisories) {
        ReportAdvisory first = advisories.getFirst();
        String identity = identity(first);
        Map<Recorded, List<String>> accounts = advisories.stream().collect(
            Collectors.groupingBy(
                this::recorded, LinkedHashMap::new, Collectors.flatMapping(this::affected, Collectors.toList())
            )
        );
        return new SoftwareFinding(
            identity, address(identity),
            advisories.stream().map(ReportAdvisory::level).min(SEVERITY).orElse(ReportSeverity.UNRATED),
            advisories.stream().map(ReportAdvisory::description).filter(text -> !text.isBlank()).findFirst().orElse(""),
            status(first), accounts.entrySet().stream().map(
                entry -> new SoftwareFinding.Account(
                    entry.getValue().stream().distinct().toList(), entry.getKey().base(), entry.getKey().fixed(),
                    entry.getKey().reason(), entry.getKey().day()
                )
            ).toList(), this.holders(advisories)
        );
    }

    // A reference no component answers to, such as the name of a file, keeps its own name.
    private Stream<String> affected(ReportAdvisory advisory) {
        String artifact = advisory.artifact();
        if (!artifact.startsWith(PURL)) {
            return Stream.of(artifact);
        }
        return this.references.getOrDefault(ComponentNames.of(artifact).key(), List.of(unlisted(artifact))).stream();
    }

    private static String unlisted(String artifact) {
        ComponentNames names = ComponentNames.of(artifact);
        return (names.name() + ' ' + names.version()).strip();
    }

    // A library packed inside another one is no component of its own, but the one that holds it is.
    private Map<String, String> holders(Collection<ReportAdvisory> advisories) {
        return advisories.stream().filter(advisory -> advisory.artifact().startsWith(PURL))
            .filter(advisory -> advisory.carrier().startsWith(PURL)).flatMap(
                advisory -> this.references.getOrDefault(ComponentNames.of(advisory.carrier()).key(), List.of())
                    .stream().limit(1).map(reference -> Map.entry(unlisted(advisory.artifact()), reference))
            ).collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue, (first, _) -> first));
    }

    private Recorded recorded(ReportAdvisory advisory) {
        Optional<ReportMitigation> mitigation = advisory.mitigation();
        boolean accepted = advisory.mitigated();
        return new Recorded(
            mitigation.map(ReportMitigation::base).map(SoftwareFindings::tagged).orElse(""),
            mitigation.map(ReportMitigation::fixed).orElse(false),
            mitigation.filter(_ -> accepted).map(ReportMitigation::reason).orElse(""),
            mitigation.map(ReportMitigation::addedOn).flatMap(SoftwareFindings::day).orElse(this.today)
        );
    }

    private static Optional<LocalDate> day(String text) {
        try {
            return Optional.of(LocalDate.parse(text));
        } catch (DateTimeParseException _) {
            return Optional.empty();
        }
    }

    private static String tagged(String base) {
        int digest = base.indexOf('@');
        return digest < 0 ? base : base.substring(0, digest);
    }

    private static SoftwareFinding.Status status(ReportAdvisory advisory) {
        if (advisory.open()) {
            return SoftwareFinding.Status.OPEN;
        }
        return advisory.awaitingFix() ? SoftwareFinding.Status.AWAITING : SoftwareFinding.Status.ACCEPTED;
    }

    // The CVE is what every reader can look up, so it stands for the identifier of a single database.
    private static String identity(ReportAdvisory advisory) {
        return Stream.concat(Stream.of(advisory.identity()), advisory.aliases().stream().sorted())
            .filter(identity -> identity.startsWith(CVE)).findFirst().orElseGet(advisory::identity);
    }

    // A name in words, as a scanner composes one for a finding of its own list, is in no database. Neither is a name
    // with characters that no database uses, which would change the address.
    private static String address(String identity) {
        if (!NUMBER.matcher(identity).matches()) {
            return "";
        }
        return DATABASES.entrySet().stream().filter(entry -> identity.startsWith(entry.getKey()))
            .map(Map.Entry::getValue).findFirst().orElse(OSV) + identity;
    }

    /**
     * What components have to share to stand in one account.
     *
     * @param base   the base image
     * @param fixed  whether a fix was published
     * @param reason the recorded reason
     * @param day    when it was recorded
     */
    private record Recorded(String base, boolean fixed, String reason, LocalDate day) {
    }
}
