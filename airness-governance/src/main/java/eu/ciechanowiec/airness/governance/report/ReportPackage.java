package eu.ciechanowiec.airness.governance.report;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * A resolved artifact and the evidence read from its published metadata and archive.
 *
 * @param coordinate complete Maven artifact coordinate
 * @param licenses   declared licenses, before policy aliases are applied
 * @param uses       every module and scope that reaches this version
 * @param notices    the license files the package ships, by their name
 */
public record ReportPackage(
    String coordinate, List<String> licenses, List<ReportUse> uses,
    Map<String, String> notices
) {

    /**
     * What the package URL of a container image starts with.
     */
    public static final String CONTAINER = "pkg:docker/";

    public ReportPackage {
        licenses = List.copyOf(licenses);
        uses = List.copyOf(uses);
        notices = Map.copyOf(notices);
    }

    /**
     * The licenses as the policy names them, each declared alternative normalized by the aliases the license check
     * declares, so one license reads the same whatever spelling its supplier chose.
     *
     * @param policy the license policy
     * @return the normalized alternatives joined by {@code OR}, empty when none is declared
     */
    public String licenseIds(ReportLicensePolicy policy) {
        return this.licenses.stream().map(policy::display).filter(license -> !license.isBlank()).distinct()
            .collect(Collectors.joining(LicenseExpression.DISJUNCTION));
    }

    /**
     * Whether the license policy judges this package. It judges every one but a tool the build runs as a container: a
     * separate program, published as an image, that no module links and no product ships.
     *
     * @return whether the package is no container image
     */
    public boolean judged() {
        return !this.coordinate.startsWith(CONTAINER);
    }

    /**
     * Whether a module reaches this artifact in what the product ships.
     *
     * @return whether its license files are reproduced as third-party notices
     */
    public boolean production() {
        return this.uses.stream().anyMatch(ReportUse::production);
    }
}
