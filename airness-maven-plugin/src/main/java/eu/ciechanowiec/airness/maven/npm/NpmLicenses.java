package eu.ciechanowiec.airness.maven.npm;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.blocklist.NpmBlocklist;
import eu.ciechanowiec.airness.governance.report.ReportLicensePolicy;
import eu.ciechanowiec.airness.governance.report.ReportPackage;
import eu.ciechanowiec.airness.maven.report.evidence.SpdxLicenses;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Holds every npm package a node project resolves to the license allowlist the Maven artifacts answer to.
 *
 * <p>One allowlist, written once in the inherited license check, judges both ecosystems. An npm package
 * declares an SPDX expression, which is read as its alternatives: the package passes when the allowlist admits
 * one of them, and an alternative joining licenses with {@code AND} only when it admits every one. A node
 * project without a readable {@code dependencies.json} fails here rather than passing as an empty inventory. A
 * package limited to other platforms is resolved but not installed on this host, so no license was read for it,
 * and it is judged where it installs. A package another package carries inside itself is held to the same allowlist,
 * under the license {@link CarriedLicense} settles, and one it leaves open is refused until the module declares it.
 * An inventory written past a failing {@code wiring} gate, which only a report-only build gets past, is named as such,
 * so a reader knows the packages it judges are not the ones the harness vouches for.
 *
 * @param policy the inherited allowlist and its spellings
 */
record NpmLicenses(ReportLicensePolicy policy) {

    private static final String MISSING = "npm dependency evidence every declared node project must leave (run the"
        + " build through package; node-gate-npm-inventory writes it at prepare-package)";
    private static final String UNWIRED = "npm evidence written past a failing wiring gate, so it describes packages"
        + " the harness does not vouch for (repair the wiring findings above)";
    private static final String MERGED = "Carried npm packages under LGPL alone that the product merges into another"
        + " file (LGPL code must ship as its own unmodified file; replace the package that carries each)";
    private static final String UNUSED = "Declarations of carried npm packages that no package the product ships"
        + " requires (delete each)";
    private static final String BLOCKED = "npm packages Airness refuses by name, whatever license they declare";
    private static final String REFUSED = "npm packages whose declared license the allowlist admits under no"
        + " alternative (replace the package, or add a license to the allowlist once its terms have been read)";

    /**
     * The verdicts over the node projects of one module.
     *
     * @param evidence the evidence locations of the module's node projects
     * @return the missing evidence, the unwired evidence, the refused licenses, the merged LGPL packages,
     *         the declarations nothing needs and the packages refused by name
     */
    List<Findings> findings(Collection<NpmEvidence> evidence) {
        List<Inventory> read = evidence.stream().map(Inventory::of).toList();
        List<String> missing = read.stream().flatMap(entry -> entry.problem().stream()).toList();
        List<String> unwired = evidence.stream().filter(NpmEvidence::wiringFailed).map(NpmEvidence::subject).toList();
        List<String> refused = read.stream().flatMap(
            entry -> entry.packages().stream().filter(NpmPackage::installed).filter(this::refuses)
                .map(
                    found -> entry.evidence().subject() + ": "
                        + refusal(found, entry.evidence().carried().place(found.purl()))
                )
        ).toList();
        List<String> blocked = read.stream().flatMap(
            entry -> entry.packages().stream().flatMap(
                found -> NpmBlocklist.refusal(
                    found.name(), found.version(), entry.evidence().subject() + found.edges().carried()
                        .map(place -> " (carried at " + place.location() + ')').orElse("")
                ).stream()
            )
        ).toList();
        return List.of(
            new Findings(MISSING, missing), new Findings(UNWIRED, unwired), new Findings(REFUSED, refused),
            new Findings(MERGED, this.merged(read)), new Findings(UNUSED, unused(read)), new Findings(BLOCKED, blocked)
        );
    }

    // LGPL code ships only as its own unmodified file, which a carried package merged into another file is not.
    private List<String> merged(Collection<Inventory> read) {
        return read.stream().filter(entry -> entry.problem().isEmpty()).flatMap(
            entry -> {
                Set<String> merged = entry.evidence().carried().merged();
                return entry.packages().stream().filter(found -> merged.contains(found.purl()))
                    .filter(found -> this.policy.lgplOnly(SpdxLicenses.alternatives(found.license()))).map(
                        found -> entry.evidence().subject() + ": "
                            + named(found, entry.evidence().carried().place(found.purl())) + " is licensed under "
                            + found.license()
                    );
            }
        ).toList();
    }

    // A module declares carried packages once for all its node projects, and one still waiting for its production build
    // can need any of them.
    private static List<String> unused(Collection<Inventory> read) {
        List<CarriedPackages> carried = read.stream().filter(entry -> entry.problem().isEmpty())
            .map(entry -> entry.evidence().carried()).toList();
        boolean settled = carried.size() == read.size()
            && carried.stream().map(CarriedPackages::pending).allMatch(List::isEmpty);
        if (!settled) {
            return List.of();
        }
        Set<String> used = carried.stream().flatMap(each -> each.declared().stream())
            .collect(Collectors.toUnmodifiableSet());
        List<String> elsewhere = read.stream().flatMap(entry -> entry.packages().stream()).filter(NpmPackage::elsewhere)
            .map(found -> found.name() + '@' + found.version()).toList();
        return read.stream().map(entry -> entry.evidence().base()).distinct()
            .flatMap(module -> CarriedLicense.declarations(module).keySet().stream())
            .filter(Predicate.not(used::contains))
            .filter(Predicate.not(component -> CarriedLicense.elsewhere(component, elsewhere))).map(
                CarriedLicense::path
            ).sorted()
            .toList();
    }

    private static String refusal(NpmPackage found, Optional<CarriedPlace> carried) {
        String declares = " declares "
            + Optional.of(found.license()).filter(text -> !text.isBlank()).orElse("no license");
        return named(found, carried) + declares + carried
            .filter(_ -> !SpdxLicenses.conclusive(found.license())).map(
                place -> " and no license file beside it settles what that means, so read its terms and commit "
                    + CarriedLicense.path(CarriedLicense.component(found.name(), found.version(), place))
                    + " with SPDX-FileCopyrightText: and SPDX-License-Identifier: lines"
            ).orElse("");
    }

    private static String named(NpmPackage found, Optional<CarriedPlace> place) {
        String name = found.version().isEmpty() ? found.name() : found.name() + '@' + found.version();
        return name + place
            .map(carried -> ", which " + carried.carrier() + " carries at " + carried.path() + ',').orElse("");
    }

    /**
     * How many resolved packages this host did not install, whose licenses are judged where they install.
     *
     * @param evidence the evidence locations of the module's node projects
     * @return the count over every readable inventory
     */
    static long elsewhere(Collection<NpmEvidence> evidence) {
        return evidence.stream().map(Inventory::of).flatMap(entry -> entry.packages().stream())
            .filter(found -> !found.installed()).count();
    }

    private boolean refuses(NpmPackage found) {
        return this.policy.refuses(
            new ReportPackage(
                found.purl(), SpdxLicenses.alternatives(found.license()), List.of(), Map.of()
            )
        );
    }

    /**
     * One node project's inventory as read: its packages, or why there are none.
     *
     * @param evidence the evidence location
     * @param packages the packages, empty when the inventory could not be read
     * @param problem  why the inventory could not be read, empty when it could
     */
    private record Inventory(NpmEvidence evidence, List<NpmPackage> packages, Optional<String> problem) {

        static Inventory of(NpmEvidence evidence) {
            try {
                return new Inventory(evidence, evidence.packages(), Optional.empty());
            } catch (IllegalStateException exception) {
                return new Inventory(evidence, List.of(), Optional.ofNullable(exception.getMessage()));
            }
        }
    }
}
