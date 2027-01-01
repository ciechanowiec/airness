package eu.ciechanowiec.airness.governance.software;

import eu.ciechanowiec.airness.governance.report.LicenseClass;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * The values of one report under the names the template reads them by.
 */
final class ReportView {

    private static final Pattern VARIANT = Pattern.compile("(?:linux|darwin|win32)-?(?:x64|arm64|musl)");
    private static final String CONTAINER = "docker";
    private static final String MAVEN = "maven";

    private final SoftwareReport report;
    private final LicenseConditions conditions;
    private final List<ReportedComponent> listed;

    ReportView(SoftwareReport report) {
        this.report = report;
        this.conditions = LicenseConditions.shipped();
        Map<String, List<Integer>> texts = texts(report.licenses().texts());
        this.listed = IntStream.range(0, report.components().size()).mapToObj(
            index -> new ReportedComponent(
                index + 1, report.components().get(index),
                texts.getOrDefault(report.components().get(index).reference(), List.of()),
                this.conditions.free(report.components().get(index).license()), Optional.empty()
            )
        ).toList();
    }

    /**
     * Every value the template reads.
     *
     * @return the values by name
     */
    Map<String, Object> values() {
        return Stream.of(
            this.origin(), this.components(), new LicenseView(this.report, this.listed, this.conditions).values(),
            new FindingView(this.report.findings(), this.listed).values(), this.source()
        ).flatMap(part -> part.entrySet().stream())
            .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    private Map<String, Object> origin() {
        SoftwareProject project = this.report.project();
        SoftwareEvidence evidence = this.report.evidence();
        Map<String, Object> values = new HashMap<>(
            Map.of(
                "name", new AsciiDocText().name(project.name()), "description", project.description(), "version",
                project.version(), "owner",
                project.owner(), "email", project.email(), "adoc", new AsciiDocText()
            )
        );
        values.putAll(
            Map.of(
                "created", evidence.created(), "scanned", evidence.scanned(), "sbomFile",
                evidence.sbomFile(), "sbomHash", evidence.sbomHash(), "drafts", evidence.drafts(), "checked",
                evidence.checked(), "browser", evidence.traits().contains(SoftwareEvidence.Trait.BROWSER), "probed",
                evidence.traits().contains(SoftwareEvidence.Trait.PROBED), "content",
                evidence.traits().contains(SoftwareEvidence.Trait.CONTENT)
            )
        );
        return values;
    }

    private Map<String, Object> components() {
        List<ReportedComponent> included = ReportedComponent.in(this.listed, ComponentGroup.INCLUDED);
        ReportedComponent example = Stream.concat(
            included.stream().filter(ReportedComponent::direct), this.listed.stream()
        ).filter(component -> !component.version().isEmpty()).findFirst().orElseThrow(
            () -> new IllegalStateException("The report has no component with a version")
        );
        Map<String, Object> values = new HashMap<>(
            Map.of(
                "total", this.listed.size(), "included", included, "inImage", ReportedComponent.in(
                    this.listed, ComponentGroup.IMAGE
                ),
                "development", ReportedComponent.in(this.listed, ComponentGroup.DEVELOPMENT), "absent",
                ReportedComponent.in(this.listed, ComponentGroup.ABSENT),
                "example", example, "images", this.report.images(), "severalImages", this.report.images().size() > 1,
                "direct", count(included, ReportedComponent::direct), "bundled", count(
                    included, ReportedComponent::bundled
                )
            )
        );
        values.putAll(
            Map.of(
                "shared", count(
                    ReportedComponent.in(this.listed, ComponentGroup.IMAGE),
                    component -> component.component().level() != LicenseClass.NOT_JUDGED
                ),
                "tools", ReportedComponent.chosen(
                    ReportedComponent.in(this.listed, ComponentGroup.DEVELOPMENT), component -> CONTAINER.equals(
                        kind(component)
                    )
                ),
                "unversioned", ReportedComponent.chosen(included, component -> component.version().isEmpty()),
                "variants",
                included.stream().anyMatch(component -> VARIANT.matcher(component.name()).find()), "npm",
                this.kind("npm"), MAVEN, this.kind(MAVEN), "java",
                included.stream().anyMatch(component -> MAVEN.equals(kind(component))), "others",
                this.listed.stream().anyMatch(component -> !MAVEN.equals(kind(component)))
            )
        );
        return values;
    }

    private Map<String, Object> source() {
        SoftwareSource source = this.report.source();
        List<Bar> areas = Arrays.stream(SourceArea.values())
            .filter(area -> source.lines().getOrDefault(area, 0) > 0)
            .map(area -> new Bar(area.label(), source.lines().getOrDefault(area, 0), color(area))).toList();
        return Map.of(
            "commit", source.commit(), "changed", source.changed(), "files", source.files(), "lines",
            areas.stream().mapToInt(Bar::value).sum(), "areas", areas, "configured", source.configured()
        );
    }

    private static String color(SourceArea area) {
        return switch (area) {
            case APPLICATION -> Bar.BLUE;
            case TESTS -> Bar.GREEN;
            default -> Bar.GRAY;
        };
    }

    private boolean kind(String kind) {
        return this.listed.stream().anyMatch(component -> kind.equals(kind(component)));
    }

    private static String kind(ReportedComponent component) {
        return component.component().identity().kind();
    }

    private static long count(Collection<ReportedComponent> components, Predicate<ReportedComponent> wanted) {
        return components.stream().filter(wanted).count();
    }

    // The numbers of the texts each component provides.
    private static Map<String, List<Integer>> texts(List<SharedLicense> texts) {
        return IntStream.range(0, texts.size()).boxed().flatMap(
            index -> texts.get(index).owners().stream().flatMap(owner -> owner.references().stream()).distinct()
                .map(reference -> Map.entry(reference, index + 1))
        ).collect(
            Collectors.groupingBy(Map.Entry::getKey, Collectors.mapping(Map.Entry::getValue, Collectors.toList()))
        );
    }
}
