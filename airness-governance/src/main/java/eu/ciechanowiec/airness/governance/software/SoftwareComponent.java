package eu.ciechanowiec.airness.governance.software;

import eu.ciechanowiec.airness.governance.report.LicenseClass;
import java.util.List;

/**
 * One component of a project, as the report and the SBOM beside it both list it.
 *
 * @param identity what names it
 * @param group    what the project uses it for
 * @param license  the license, with alternatives joined by {@code OR} and licenses that apply together by {@code AND},
 *                 empty when none is stated
 * @param level    the class the license policy puts it in
 * @param direct   whether the project itself uses it
 * @param bundled  whether another component contains it
 * @param images   the paths of the Dockerfiles whose images hold it
 */
public record SoftwareComponent(
    Identity identity, ComponentGroup group, String license, LicenseClass level, boolean direct, boolean bundled,
    List<String> images
) {

    public SoftwareComponent {
        images = List.copyOf(images);
    }

    /**
     * The reference that names it in the SBOM.
     *
     * @return the reference
     */
    public String reference() {
        return this.identity.reference();
    }

    /**
     * The name its registry knows it by.
     *
     * @return the name
     */
    public String name() {
        return this.identity.name();
    }

    /**
     * The version.
     *
     * @return the version, empty when nothing states one
     */
    public String version() {
        return this.identity.version();
    }

    /**
     * What names a component.
     *
     * @param reference the reference that names it in the SBOM
     * @param name      the name its registry knows it by
     * @param version   the version, empty when nothing states one
     * @param kind      the type of its package URL, such as {@code npm}
     */
    public record Identity(String reference, String name, String version, String kind) {
    }
}
