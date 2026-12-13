package eu.ciechanowiec.airness.governance.report;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * The inherited license check's allowlist and spelling merges, read rather than duplicated.
 *
 * @param allowed identifiers admitted by the check
 * @param aliases declared spelling to admitted identifier
 */
public record ReportLicensePolicy(Set<String> allowed, Map<String, String> aliases) {

    public ReportLicensePolicy {
        allowed = Set.copyOf(allowed);
        aliases = Map.copyOf(aliases);
        if (allowed.isEmpty()) {
            throw new IllegalArgumentException("The inherited license allowlist is empty");
        }
    }

    /**
     * Normalizes a spelling exactly as the license check's merges declare.
     *
     * @param declared supplier's license declaration
     * @return policy identifier, or the unchanged declaration
     */
    public String normalized(String declared) {
        return this.aliases.getOrDefault(declared, declared);
    }

    /**
     * One declared alternative as the policy names it: the identifier the check's merges map it to, or, for licenses
     * joined as an npm expression joins them, each license so normalized.
     *
     * @param alternative one declared alternative
     * @return the alternative the report shows
     */
    public String display(String alternative) {
        return String.join(" AND ", this.conjuncts(alternative));
    }

    /**
     * Classifies all declared alternatives using the check's admitted-license semantics.
     *
     * <p>An alternative that joins licenses with {@code AND}, as an npm expression can, is admitted only
     * when every one of them is.
     *
     * @param licenses supplier declarations
     * @return license class
     */
    public LicenseClass classification(List<String> licenses) {
        List<List<String>> admitted = this.admitted(licenses);
        if (admitted.isEmpty()) {
            return LicenseClass.OUTSIDE_POLICY;
        }
        return admitted.stream().allMatch(conjuncts -> conjuncts.stream().anyMatch(ReportLicensePolicy::copyleft))
            ? LicenseClass.WEAK_COPYLEFT : LicenseClass.PERMISSIVE;
    }

    // One alternative is a license, or licenses joined as an npm expression joins them, every one of which the
    // allowlist must admit (LicenseExpression). A license name that itself contains AND, as the CDDL's long name
    // does, is one license, so an alternative the allowlist or its spellings admit whole is never split.
    private List<String> conjuncts(String alternative) {
        String whole = this.normalized(alternative);
        return this.allowed.contains(whole) ? List.of(whole)
            : Stream.of(alternative.split(LicenseExpression.CONJUNCTION, -1)).map(String::strip)
                .map(this::normalized).toList();
    }

    /**
     * The alternative a product that ships the package takes it under: the first admitted one that carries no
     * copyleft condition, else the first admitted copyleft one that is not an LGPL license, else the first admitted
     * one. A package offered as {@code LGPL-2.1 OR Apache-2.0} is therefore shipped under Apache-2.0, and one offered
     * as {@code LGPL-2.1 OR EPL-2.0} under EPL-2.0, whichever comes first, because the LGPL lets a product ship the
     * package only as its own unmodified file while the other copyleft licenses bind only the package's own files.
     *
     * @param licenses supplier declarations, each one alternative
     * @return the chosen alternative as the policy names it
     * @throws IllegalArgumentException when the allowlist admits no alternative
     */
    public String chosen(List<String> licenses) {
        List<List<String>> admitted = this.admitted(licenses);
        return first(admitted, conjuncts -> conjuncts.stream().noneMatch(ReportLicensePolicy::copyleft))
            .or(() -> first(admitted, conjuncts -> conjuncts.stream().noneMatch(ReportLicensePolicy::lgpl)))
            .or(() -> admitted.stream().findFirst())
            .map(conjuncts -> String.join(" AND ", conjuncts))
            .orElseThrow(() -> new IllegalArgumentException("No admitted license among " + licenses));
    }

    private static Optional<List<String>> first(List<List<String>> admitted, Predicate<List<String>> wanted) {
        return admitted.stream().filter(wanted).findFirst();
    }

    /**
     * Whether every admitted alternative binds the package to the GNU Lesser General Public License, so a product
     * may ship it only as its own unmodified, replaceable file.
     *
     * @param licenses supplier declarations, each one alternative
     * @return whether some alternative is admitted and each admitted one names an LGPL license
     */
    public boolean lgplOnly(List<String> licenses) {
        List<List<String>> admitted = this.admitted(licenses);
        return !admitted.isEmpty() && admitted.stream()
            .allMatch(conjuncts -> conjuncts.stream().anyMatch(ReportLicensePolicy::lgpl));
    }

    private static boolean lgpl(String license) {
        return license.startsWith("LGPL-");
    }

    private List<List<String>> admitted(List<String> licenses) {
        return licenses.stream().map(this::conjuncts).filter(this.allowed::containsAll).toList();
    }

    /**
     * Whether the dependency violates the inherited allowlist.
     *
     * @param entry resolved artifact
     * @return whether no declared alternative is admitted
     */
    public boolean refuses(ReportPackage entry) {
        return this.classification(entry.licenses()) == LicenseClass.OUTSIDE_POLICY;
    }

    /**
     * Whether an admitted license carries a file-level or library-level copyleft condition. The Ruby license is among
     * them, because it conditions a distribution in binary form on directions to the source.
     *
     * @param license an admitted identifier
     * @return whether the license is admitted only for components used unmodified
     */
    static boolean copyleft(String license) {
        return "Ruby".equals(license) || Stream.of("LGPL-", "MPL-", "EPL-", "CPL-", "CDDL-", "GPL-")
            .anyMatch(license::startsWith);
    }
}
