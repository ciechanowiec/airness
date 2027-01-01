package eu.ciechanowiec.airness.governance.software;

import eu.ciechanowiec.airness.governance.report.FixDeadline;
import java.util.Arrays;
import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * What the template reads about the vulnerabilities.
 *
 * @param findings   the vulnerabilities
 * @param components the listed components by their reference
 */
record FindingView(List<SoftwareFinding> findings, Map<String, ReportedComponent> components) {

    FindingView {
        findings = List.copyOf(findings);
        components = Map.copyOf(components);
    }

    FindingView(List<SoftwareFinding> findings, Collection<ReportedComponent> listed) {
        this(
            findings, listed.stream().collect(
                Collectors.toUnmodifiableMap(component -> component.component().reference(), component -> component)
            )
        );
    }

    Map<String, Object> values() {
        Map<SoftwareFinding.Status, List<ListedFinding>> found = new EnumMap<>(SoftwareFinding.Status.class);
        this.findings.forEach(
            finding -> found.merge(
                finding.status(), List.of(this.listed(finding)),
                (first, second) -> Stream.concat(first.stream(), second.stream()).toList()
            )
        );
        List<ListedFinding> awaiting = found.getOrDefault(SoftwareFinding.Status.AWAITING, List.of());
        return Map.of(
            "findings", Arrays.stream(SoftwareFinding.Status.values())
                .flatMap(status -> found.getOrDefault(status, List.of()).stream()).toList(),
            "open", found.getOrDefault(SoftwareFinding.Status.OPEN, List.of()), "awaiting", awaiting, "accepted",
            found.getOrDefault(SoftwareFinding.Status.ACCEPTED, List.of()), "installedByImage",
            awaiting.stream().flatMap(finding -> finding.finding().accounts().stream())
                .anyMatch(account -> account.base().isEmpty()),
            "fixDays", awaiting.stream().flatMap(finding -> finding.finding().accounts().stream())
                .map(SoftwareFinding.Account::base).filter(Predicate.not(String::isEmpty)).findFirst()
                .map(_ -> String.valueOf(FixDeadline.DAYS))
                .orElse("")
        );
    }

    private ListedFinding listed(SoftwareFinding finding) {
        List<String> references = finding.accounts().stream().flatMap(account -> account.references().stream())
            .distinct().toList();
        return new ListedFinding(
            finding, references.stream().map(
                reference -> Optional.ofNullable(this.components.get(reference))
                    .orElseGet(() -> ReportedComponent.unlisted(reference, this.holder(finding, reference)))
            ).toList()
        );
    }

    private Optional<ReportedComponent> holder(SoftwareFinding finding, String name) {
        return Optional.ofNullable(finding.holders().get(name)).map(this.components::get);
    }
}
