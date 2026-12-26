package eu.ciechanowiec.airness.governance.version;

import eu.ciechanowiec.airness.governance.Findings;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * Every {@code package.json} of the repository names one version of each npm package, and the packages that have to
 * fit an analyzer Airness pins name the major version that fits it.
 *
 * <p>A package is compared under the name it is declared by, so an alias that installs a second version beside the
 * first, as in {@code npm:react@18.3.1}, is a package of its own.
 */
public final class PackageAgreementCheck {

    private static final String DIFFERING
        = "npm packages the repository names in more than one version (name one everywhere)";
    private static final String UNFIT = "npm packages that don't fit the Vitest Airness pins";
    // jest-dom 8 is the line whose peer range admits Vitest 5, which @airness/node pins. The two move together.
    private static final Map<String, String> MAJORS = Map.of("@testing-library/jest-dom", "8");

    private final int scanned;
    private final List<String> differing;
    private final List<String> unfit;

    /**
     * Compares every declaration with the others of its package.
     *
     * @param packages the direct dependencies every {@code package.json} declares, peers left out
     */
    public PackageAgreementCheck(Collection<NamedPackage> packages) {
        Map<String, List<NamedPackage>> named = packages.stream()
            .collect(Collectors.groupingBy(NamedPackage::name, TreeMap::new, Collectors.toList()));
        this.scanned = packages.size();
        this.differing = named.entrySet().stream()
            .filter(entry -> entry.getValue().stream().map(NamedPackage::version).distinct().count() > 1)
            .map(
                entry -> Differences.of(
                    entry.getKey(), entry.getValue(), NamedPackage::version, NamedPackage::location
                )
            ).toList();
        this.unfit = packages.stream()
            .filter(held -> !MAJORS.getOrDefault(held.name(), held.major()).equals(held.major()))
            .map(
                held -> "%s: %s %s; use major version %s".formatted(
                    held.location(), held.name(), held.version(), MAJORS.get(held.name())
                )
            ).toList();
    }

    /**
     * How many declarations were compared, which a caller logs so the reach of a clean verdict is on record.
     *
     * @return the number of declarations
     */
    public int scanned() {
        return this.scanned;
    }

    /**
     * Every package named in more than one version, and every one whose major version doesn't fit.
     *
     * @return one verdict per rule
     */
    public List<Findings> findings() {
        return List.of(new Findings(DIFFERING, this.differing), new Findings(UNFIT, this.unfit));
    }
}
