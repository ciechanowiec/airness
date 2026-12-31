package eu.ciechanowiec.airness.governance.software;

import eu.ciechanowiec.airness.governance.report.LicenseClass;
import eu.ciechanowiec.airness.governance.report.ReportLicensePolicy;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * What the template reads about the licenses.
 *
 * @param report     the report
 * @param listed     its components
 * @param conditions the conditions of the licenses
 */
record LicenseView(SoftwareReport report, List<ReportedComponent> listed, LicenseConditions conditions) {

    LicenseView {
        listed = List.copyOf(listed);
    }

    Map<String, Object> values() {
        List<ReportedComponent> included = ReportedComponent.in(this.listed, ComponentGroup.INCLUDED);
        List<ReportedComponent> image = ReportedComponent.in(this.listed, ComponentGroup.IMAGE);
        List<LicenseConditions.Row> rows = included.stream().map(ReportedComponent::license)
            .flatMap(LicenseConditions::named).collect(Collectors.groupingBy(name -> name, Collectors.counting()))
            .entrySet().stream()
            .sorted(
                Map.Entry.<String, Long>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey())
            ).map(Map.Entry::getKey).map(this.conditions::row).toList();
        return Map.of(
            "permissive", this.policy(false), "weak", this.policy(true), "refused",
            ReportedComponent.chosen(this.listed, component -> level(component) == LicenseClass.OUTSIDE_POLICY),
            "missing",
            ReportedComponent.chosen(included, component -> component.texts().isEmpty() && !component.free()), "source",
            Stream.concat(
                included.stream().filter(LicenseView::sourceDuty),
                image.stream().filter(component -> Copyleft.named(component.license()))
            ).toList(), "unstated", ReportedComponent.chosen(image, component -> component.license().isEmpty()),
            "conditions", rows,
            "summarized", rows.stream().map(LicenseConditions.Row::name).allMatch(this.conditions::summarizes), "chart",
            LicenseChart.of(included.stream().map(ReportedComponent::component).toList()), "texts", this.printed()
        );
    }

    private List<Map<String, Object>> printed() {
        Map<String, ReportedComponent> known = this.listed.stream().collect(
            Collectors.toUnmodifiableMap(component -> component.component().reference(), component -> component)
        );
        return IntStream.range(0, this.report.licenses().texts().size())
            .mapToObj(index -> PrintedText.of(index + 1, this.report.licenses().texts().get(index), known)).toList();
    }

    private List<String> policy(boolean copyleft) {
        LicenseClass wanted = copyleft ? LicenseClass.WEAK_COPYLEFT : LicenseClass.PERMISSIVE;
        ReportLicensePolicy policy = this.report.licenses().policy();
        return policy.allowed().stream().filter(license -> policy.classification(List.of(license)) == wanted).sorted()
            .toList();
    }

    private static LicenseClass level(ReportedComponent component) {
        return component.component().level();
    }

    private static boolean sourceDuty(ReportedComponent component) {
        boolean refused = level(component) == LicenseClass.OUTSIDE_POLICY && Copyleft.named(component.license());
        return refused || level(component) == LicenseClass.WEAK_COPYLEFT;
    }
}
