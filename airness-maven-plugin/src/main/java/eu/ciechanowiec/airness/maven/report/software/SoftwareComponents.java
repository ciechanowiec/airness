package eu.ciechanowiec.airness.maven.report.software;

import com.fasterxml.jackson.databind.JsonNode;
import eu.ciechanowiec.airness.governance.report.LicenseClass;
import eu.ciechanowiec.airness.governance.report.LicenseExpression;
import eu.ciechanowiec.airness.governance.report.ReportImagePackage;
import eu.ciechanowiec.airness.governance.report.ReportInventory;
import eu.ciechanowiec.airness.governance.report.ReportPackage;
import eu.ciechanowiec.airness.governance.report.ReportUse;
import eu.ciechanowiec.airness.governance.software.ComponentGroup;
import eu.ciechanowiec.airness.governance.software.SoftwareComponent;
import eu.ciechanowiec.airness.maven.npm.CarriedPlace;
import eu.ciechanowiec.airness.maven.report.evidence.CycloneDx;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Reads the components of the report from the SBOM itself, so the two can't list different ones. What the SBOM holds
 * beside them is the project: its modules, its images and the systems those are built on.
 *
 * @param packages the packages the license policy knows, by their reference
 * @param images   the licenses of the packages the images hold, by their reference
 * @param policy   the inventory, which classifies licenses
 * @param own      the project itself
 */
record SoftwareComponents(
    Map<String, ReportPackage> packages, Map<String, List<String>> images, ReportInventory policy, OwnParts own
) {

    private static final Set<String> PROJECT_PARTS = Set.of("application", "operating-system", "container");
    private static final String TYPE = "type";
    private static final String INSTALLED = "airness:installed";
    private static final String NOT_INSTALLED = "false";
    private static final Comparator<SoftwareComponent> ORDER = Comparator.comparing(SoftwareComponent::group)
        .thenComparing(component -> component.name().toLowerCase(Locale.ROOT)).thenComparing(SoftwareComponent::version)
        .thenComparing(SoftwareComponent::reference);

    SoftwareComponents {
        packages = Map.copyOf(packages);
        images = Map.copyOf(images);
    }

    /**
     * Prepares the reading of an SBOM.
     *
     * @param inventory the evaluated packages
     * @param own       the project itself
     * @return the reader
     */
    static SoftwareComponents of(ReportInventory inventory, OwnParts own) {
        return new SoftwareComponents(
            inventory.packages().stream().collect(
                Collectors.toUnmodifiableMap(ReportPackage::coordinate, entry -> entry)
            ),
            inventory.images().stream().collect(
                Collectors.toUnmodifiableMap(
                    ReportImagePackage::purl, ReportImagePackage::licenses, (first, _) -> first
                )
            ), inventory, own
        );
    }

    /**
     * Reads the components.
     *
     * @param sbom the SBOM
     * @return the components, by group and name
     * @throws IllegalStateException when the SBOM lists something nothing accounts for, or leaves a package out
     */
    List<SoftwareComponent> read(JsonNode sbom) {
        List<SoftwareComponent> components = sbom.path("components").valueStream()
            .flatMap(entry -> this.component(entry).stream()).sorted(ORDER).toList();
        Set<String> listed = components.stream().map(SoftwareComponent::reference)
            .collect(Collectors.toUnmodifiableSet());
        List<String> omitted = this.packages.keySet().stream()
            .filter(reference -> !listed.contains(reference) && !this.own.module(reference)).sorted().toList();
        if (!omitted.isEmpty()) {
            throw new IllegalStateException("The SBOM leaves out components of the report: " + omitted);
        }
        return components;
    }

    // The modules and node projects, the images and the systems they are built on are the project, not its components.
    private Optional<SoftwareComponent> component(JsonNode entry) {
        String reference = entry.path(CycloneDx.REFERENCE).asText();
        if (this.own.module(reference)) {
            return Optional.empty();
        }
        Optional<SoftwareComponent> known = Optional.ofNullable(this.packages.get(reference))
            .map(judged -> this.known(judged, entry));
        boolean part = PROJECT_PARTS.contains(entry.path(TYPE).asText()) || this.own.member(reference);
        return known.isPresent() || part ? known
            : Optional.of(this.unjudged(entry));
    }

    // What the license policy never read: a package only an image holds, or one limited to other platforms.
    private SoftwareComponent unjudged(JsonNode entry) {
        Stream<ComponentGroup> absent = properties(entry, INSTALLED).filter(NOT_INSTALLED::equals)
            .map(_ -> ComponentGroup.ABSENT);
        Stream<ComponentGroup> image = properties(entry, CycloneDx.IMAGE).map(_ -> ComponentGroup.IMAGE);
        return Stream.concat(image, absent).findFirst().map(group -> this.other(entry, group)).orElseThrow(
            () -> new IllegalStateException(
                "The SBOM lists " + entry.path(CycloneDx.REFERENCE).asText() + ", which the report can't account for"
            )
        );
    }

    private SoftwareComponent known(ReportPackage entry, JsonNode listed) {
        ComponentNames names = ComponentNames.of(entry.coordinate());
        Stream<ReportUse> production = entry.uses().stream().filter(ReportUse::production);
        return new SoftwareComponent(
            names.identity(entry.coordinate()),
            group(entry, listed),
            entry.licenseIds(this.policy.policy()), this.policy.classification(entry),
            production.anyMatch(use -> "Direct".equals(use.relationLabel())),
            bundled(entry, listed), properties(listed, CycloneDx.IMAGE)
                .distinct().sorted().toList()
        );
    }

    private SoftwareComponent other(JsonNode entry, ComponentGroup group) {
        String reference = entry.path(CycloneDx.REFERENCE).asText();
        ComponentNames names = ComponentNames.of(reference);
        return new SoftwareComponent(
            names.identity(reference), group,
            String.join(LicenseExpression.DISJUNCTION, this.images.getOrDefault(reference, List.of())),
            LicenseClass.NOT_JUDGED, false, false,
            properties(entry, CycloneDx.IMAGE).distinct().sorted().toList()
        );
    }

    // A development tool that an image holds ships with it, so it is no mere tool there.
    private static ComponentGroup group(ReportPackage entry, JsonNode listed) {
        ComponentGroup unshipped = properties(listed, CycloneDx.IMAGE).findAny().isPresent() ? ComponentGroup.IMAGE
            : ComponentGroup.DEVELOPMENT;
        return entry.production() ? ComponentGroup.INCLUDED : unshipped;
    }

    private static boolean bundled(ReportPackage entry, JsonNode listed) {
        return properties(listed, CarriedPlace.PROPERTY).findAny().isPresent()
            || entry.uses().stream().map(ReportUse::relation).anyMatch(ReportUse.BUNDLED::equals);
    }

    private static Stream<String> properties(JsonNode component, String name) {
        return component.path("properties").valueStream()
            .filter(property -> name.equals(property.path("name").asText()))
            .map(property -> property.path("value").asText());
    }
}
