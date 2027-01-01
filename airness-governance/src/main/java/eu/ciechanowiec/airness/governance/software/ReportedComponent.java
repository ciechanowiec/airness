package eu.ciechanowiec.airness.governance.software;

import eu.ciechanowiec.airness.governance.report.LicenseClass;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * A component with its place in the report.
 *
 * @param number    its number in the list of components, 0 for something the list doesn't hold
 * @param component the component
 * @param texts     the numbers of the license texts it provides
 * @param free      whether its license can be met without a text
 * @param holder    the listed component that holds this one inside itself, for one the list doesn't hold
 */
public record ReportedComponent(
    int number, SoftwareComponent component, List<Integer> texts, boolean free, Optional<ReportedComponent> holder
) {

    private static final Map<String, String> REGISTRIES = Map.of(
        "npm", "https://www.npmjs.com/package/%s/v/%s", "gem", "https://rubygems.org/gems/%s/versions/%s",
        "maven", "https://central.sonatype.com/artifact/%s/%s"
    );

    public ReportedComponent {
        texts = List.copyOf(texts);
    }

    /**
     * Something a scanner names that is no component of the list, such as a file.
     *
     * @param name   the name as the scanner writes it
     * @param holder the listed component that holds it inside itself, if any
     * @return the entry, which has no place to link to
     */
    static ReportedComponent unlisted(String name, Optional<ReportedComponent> holder) {
        return new ReportedComponent(
            0, new SoftwareComponent(
                new SoftwareComponent.Identity(name, name, "", ""),
                holder.map(ReportedComponent::component).map(SoftwareComponent::group)
                    .orElse(ComponentGroup.DEVELOPMENT),
                "", LicenseClass.NOT_JUDGED, false, false, holder.map(ReportedComponent::images).orElse(List.of())
            ), List.of(), false, holder
        );
    }

    /**
     * The components of a group.
     *
     * @param components the components
     * @param group      the group
     * @return those of the group, in their order
     */
    static List<ReportedComponent> in(List<ReportedComponent> components, ComponentGroup group) {
        return chosen(components, entry -> entry.component().group() == group);
    }

    /**
     * The components a condition holds for.
     *
     * @param components the components
     * @param wanted     the condition
     * @return those it holds for, in their order
     */
    static List<ReportedComponent> chosen(List<ReportedComponent> components, Predicate<ReportedComponent> wanted) {
        return components.stream().filter(wanted).toList();
    }

    /**
     * Whether the list of components holds it.
     *
     * @return whether it has a place to link to
     */
    public boolean listed() {
        return this.number > 0;
    }

    /**
     * The name its registry knows it by.
     *
     * @return the name
     */
    public String name() {
        return this.component.name();
    }

    /**
     * The version.
     *
     * @return the version, empty when none is stated
     */
    public String version() {
        return this.component.version();
    }

    /**
     * The license.
     *
     * @return the expression, empty when none is stated
     */
    public String license() {
        return this.component.license();
    }

    /**
     * What the project uses it for, as the template names it.
     *
     * @return the key of the group, which a component inside a listed one shares with it, empty for anything else the
     *         list doesn't hold
     */
    public String group() {
        return this.listed() || this.holder.isPresent() ? this.component.group().key() : "";
    }

    /**
     * The images that hold it.
     *
     * @return the paths of their Dockerfiles
     */
    public List<String> images() {
        return this.component.images();
    }

    /**
     * Whether the project itself uses it.
     *
     * @return whether it is a direct dependency
     */
    public boolean direct() {
        return this.component.direct();
    }

    /**
     * Whether another component contains it.
     *
     * @return whether it is bundled
     */
    public boolean bundled() {
        return this.component.bundled();
    }

    /**
     * Its page in the public registry it comes from.
     *
     * @return the address, empty for a bundled component and for one no such registry publishes
     */
    public String page() {
        boolean published = !this.bundled() && !this.version().isEmpty();
        String page = published ? REGISTRIES.getOrDefault(this.component.identity().kind(), "") : "";
        return page.isEmpty() ? "" : page.formatted(encoded(this.published()), encoded(this.version()));
    }

    // The archives of one Maven release share its page, whatever classifier the name ends with.
    private String published() {
        String[] parts = this.name().split(":", -1);
        return parts.length < 2 ? this.name() : parts[0] + '/' + parts[1];
    }

    private static String encoded(String part) {
        return URLEncoder.encode(part, StandardCharsets.UTF_8).replace("+", "%20").replace("%40", "@")
            .replace("%2F", "/");
    }
}
