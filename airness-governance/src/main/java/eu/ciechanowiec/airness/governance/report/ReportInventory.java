package eu.ciechanowiec.airness.governance.report;

import java.util.List;
import java.util.stream.Stream;

/**
 * License and vulnerability evidence for all participating modules.
 *
 * @param packages   resolved artifact versions
 * @param advisories all scanner findings, including mitigated findings
 * @param policy     the license policy the build enforces
 * @param images     the packages the shipped container images hold, which the policy doesn't judge
 */
public record ReportInventory(
    List<ReportPackage> packages, List<ReportAdvisory> advisories,
    ReportLicensePolicy policy, List<ReportImagePackage> images
) {

    public ReportInventory {
        packages = List.copyOf(packages);
        advisories = List.copyOf(advisories.stream().sorted(ReportAdvisory.TRIAGE).toList());
        images = List.copyOf(images);
    }

    /**
     * The evidence of a build that ships no container image.
     *
     * @param packages   resolved artifact versions
     * @param advisories all scanner findings, including mitigated findings
     * @param policy     the license policy the build enforces
     */
    public ReportInventory(List<ReportPackage> packages, List<ReportAdvisory> advisories, ReportLicensePolicy policy) {
        this(packages, advisories, policy, List.of());
    }

    /**
     * Names the exact evidence that prevents a dependency-policy pass.
     *
     * @return license refusals and open advisories
     */
    public List<String> failures() {
        return Stream.concat(
            this.refused().stream()
                .map(entry -> "License outside inherited policy: " + entry.coordinate() + " " + entry.licenses()),
            this.open().stream()
                .map(advisory -> "Open vulnerability: " + advisory.identity() + " in " + advisory.artifact())
        ).toList();
    }

    /**
     * The advisories no recorded mitigation covers.
     *
     * @return open advisories, most severe first
     */
    public List<ReportAdvisory> open() {
        return this.advisories.stream().filter(ReportAdvisory::open).toList();
    }

    /**
     * The class the license policy puts a package in.
     *
     * @param entry a listed package
     * @return the class, {@link LicenseClass#NOT_JUDGED} for a package the policy doesn't judge
     */
    public LicenseClass classification(ReportPackage entry) {
        return entry.judged() ? this.policy.classification(entry.licenses()) : LicenseClass.NOT_JUDGED;
    }

    /**
     * The artifact versions the policy judges and admits no declared license of.
     *
     * @return refused packages
     */
    public List<ReportPackage> refused() {
        return this.packages.stream()
            .filter(entry -> this.classification(entry) == LicenseClass.OUTSIDE_POLICY).toList();
    }
}
