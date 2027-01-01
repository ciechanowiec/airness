package eu.ciechanowiec.airness.governance.software;

import eu.ciechanowiec.airness.governance.report.LicenseClass;
import eu.ciechanowiec.airness.governance.report.ReportLicensePolicy;
import eu.ciechanowiec.airness.governance.report.ReportSeverity;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.experimental.UtilityClass;

/**
 * Invented projects of every kind the software report has to describe.
 */
@UtilityClass
final class SoftwareReports {

    static final String WEB = "web/Dockerfile";
    static final String MAIL = "mail/Dockerfile";
    static final String NODE = "node:26-alpine";
    static final String JAVA = "eclipse-temurin:25-jre-alpine";
    static final LocalDate RECORDED = LocalDate.of(2026, 10, 13);
    private static final String MIT = "MIT";
    private static final String NPM = "npm";
    private static final Instant CREATED = Instant.parse("2027-01-03T09:05:59Z");

    /**
     * A program that uses nothing but build tools.
     */
    static SoftwareReport bare() {
        return new SoftwareReport(
            project("tiny-tool"), List.of(component("kit", "1.0", ComponentGroup.DEVELOPMENT, MIT)),
            licenses(List.of()), List.of(), List.of(), source(List.of()), evidence(List.of(), true, Set.of())
        );
    }

    /**
     * A Java library without an image, whose components carry no license text.
     */
    static SoftwareReport library() {
        SoftwareComponent parser = new SoftwareComponent(
            new SoftwareComponent.Identity("org.sample:parser:jar:2.0", "org.sample:parser", "2.0", "maven"),
            ComponentGroup.INCLUDED, "EPL-2.0 OR Apache-2.0", LicenseClass.PERMISSIVE, true, false, List.of()
        );
        return new SoftwareReport(
            project("Tide Relay"),
            List.of(
                parser, component("free", "3.0", ComponentGroup.INCLUDED, "0BSD"),
                component("kit", "1.0", ComponentGroup.DEVELOPMENT, MIT)
            ), licenses(List.of()), List.of(),
            List.of(
                finding(
                    "CVE-2026-1", ReportSeverity.LOW, SoftwareFinding.Status.ACCEPTED, List.of(accepted("parser.js"))
                ),
                new SoftwareFinding(
                    "CVE-2026-9", "", ReportSeverity.HIGH, "", SoftwareFinding.Status.ACCEPTED,
                    List.of(accepted("inner 5.5")), Map.of("inner 5.5", "kit")
                )
            ), source(List.of("build pipelines")), evidence(List.of(), true, Set.of())
        );
    }

    /**
     * A web application with one image and one of every trouble.
     */
    static SoftwareReport troubled() {
        return new SoftwareReport(
            project("Harbor Desk"), List.of(
                judged(component("bad", "1.0", ComponentGroup.INCLUDED, "GPL-3.0-only"), LicenseClass.OUTSIDE_POLICY),
                component("left|pad+plus", "1.3.0", ComponentGroup.INCLUDED, MIT),
                bundled(), judged(
                    component("weak", "2.0", ComponentGroup.INCLUDED, "MPL-2.0"), LicenseClass.WEAK_COPYLEFT
                ),
                judged(
                    component("busybox", "1.38", ComponentGroup.IMAGE, "GPL-2.0-only"), LicenseClass.NOT_JUDGED, WEB
                ),
                judged(component("runtime", "26", ComponentGroup.IMAGE, ""), LicenseClass.NOT_JUDGED, WEB),
                tool("scanner"), component("other-system", "1.0", ComponentGroup.ABSENT, "")
            ), licenses(
                List.of(
                    new SharedLicense(
                        "Permission is granted.\n....\ninclude::x[]", false, List.of(
                            new SharedLicense.Owner(List.of("Copyright 2026 A | B"), List.of("left|pad+plus")),
                            new SharedLicense.Owner(List.of(), List.of("inner"))
                        )
                    )
                )
            ), List.of(new SoftwareImage(WEB, NODE)), List.of(
                finding(
                    "GHSA-aaaa-bbbb-cccc", ReportSeverity.UNRATED, SoftwareFinding.Status.OPEN, List.of(open("bad"))
                ),
                finding(
                    "CVE-2026-2", ReportSeverity.HIGH, SoftwareFinding.Status.AWAITING,
                    List.of(awaiting(NODE, true, "busybox"))
                )
            ), source(List.of("container images", "the development environment")),
            evidence(
                List.of("The examined source code contained changes."), true,
                Set.of(SoftwareEvidence.Trait.BROWSER, SoftwareEvidence.Trait.PROBED, SoftwareEvidence.Trait.CONTENT)
            )
        );
    }

    /**
     * A project with several images, several of everything, and checks nobody enforced.
     */
    static SoftwareReport fleet() {
        return new SoftwareReport(
            project("Freight Desk"), List.of(
                component("kit", "1.0", ComponentGroup.INCLUDED, MIT),
                judged(component("busybox", "1.38", ComponentGroup.IMAGE, MIT), LicenseClass.NOT_JUDGED, MAIL, WEB),
                judged(component("runtime", "25", ComponentGroup.IMAGE, ""), LicenseClass.NOT_JUDGED, MAIL),
                judged(component("tls", "3.5", ComponentGroup.IMAGE, ""), LicenseClass.NOT_JUDGED, MAIL),
                tool("builder"), tool("scanner")
            ), licenses(List.of()), List.of(new SoftwareImage(MAIL, JAVA), new SoftwareImage(WEB, NODE)), List.of(
                finding(
                    "CVE-2026-3", ReportSeverity.CRITICAL, SoftwareFinding.Status.AWAITING,
                    List.of(
                        awaiting(NODE, true, "busybox"), awaiting(JAVA, false, "runtime"), awaiting("", false, "tls")
                    )
                ),
                finding(
                    "CVE-2026-4", ReportSeverity.UNRATED, SoftwareFinding.Status.AWAITING,
                    List.of(awaiting(JAVA, false, "runtime"))
                ),
                finding(
                    "CVE-2026-5", ReportSeverity.MEDIUM, SoftwareFinding.Status.ACCEPTED,
                    List.of(accepted("builder", "scanner"), accepted("kit"))
                )
            ), source(List.of("container images")),
            evidence(List.of("Only some modules were built.", "The build didn't fail on errors."), false, Set.of())
        );
    }

    static SoftwareFinding finding(
        String identity, ReportSeverity severity, SoftwareFinding.Status status, List<SoftwareFinding.Account> accounts
    ) {
        return new SoftwareFinding(
            identity, "https://example.org/" + identity, severity, severity == ReportSeverity.UNRATED ? ""
                : "A *flaw*.",
            status, accounts, Map.of()
        );
    }

    static SoftwareFinding.Account awaiting(String base, boolean fixed, String... references) {
        return new SoftwareFinding.Account(List.of(references), base, fixed, "", RECORDED);
    }

    static SoftwareComponent component(String name, String version, ComponentGroup group, String license) {
        return new SoftwareComponent(
            new SoftwareComponent.Identity(name, name, version, NPM), group, license, LicenseClass.PERMISSIVE, true,
            false,
            List.of()
        );
    }

    static SoftwareComponent judged(SoftwareComponent component, LicenseClass level, String... images) {
        return new SoftwareComponent(
            component.identity(), component.group(), component.license(), level, true, false, List.of(images)
        );
    }

    private static SoftwareFinding.Account open(String... references) {
        return awaiting("", false, references);
    }

    private static SoftwareFinding.Account accepted(String... references) {
        return new SoftwareFinding.Account(List.of(references), "", false, "Nothing calls " + references[0], RECORDED);
    }

    private static SoftwareComponent bundled() {
        return new SoftwareComponent(
            new SoftwareComponent.Identity("inner", "inner", "", NPM), ComponentGroup.INCLUDED, MIT,
            LicenseClass.PERMISSIVE,
            false, true, List.of()
        );
    }

    private static SoftwareComponent tool(String name) {
        return new SoftwareComponent(
            new SoftwareComponent.Identity(name, name, "v1", "docker"), ComponentGroup.DEVELOPMENT, MIT,
            LicenseClass.NOT_JUDGED, false, false, List.of()
        );
    }

    private static SoftwareProject project(String name) {
        return new SoftwareProject(name, "A tool: see https://example.org/a_b, #1.", "2.4.0", "Sample GmbH", "a@b.org");
    }

    private static SoftwareReport.Licenses licenses(List<SharedLicense> texts) {
        return new SoftwareReport.Licenses(
            new ReportLicensePolicy(Set.of(MIT, "Apache-2.0", "0BSD", "MPL-2.0", "EPL-2.0"), Map.of()), texts
        );
    }

    private static SoftwareSource source(List<String> configured) {
        return new SoftwareSource(
            "0123456789abcdef", false, 1, Map.of(SourceArea.APPLICATION, 1200, SourceArea.GENERATED, 1), configured
        );
    }

    private static SoftwareEvidence evidence(
        List<String> drafts, boolean checked, Set<SoftwareEvidence.Trait> traits
    ) {
        return new SoftwareEvidence(
            CREATED, CREATED, "sbom-sample.json", "feed", drafts, checked, traits
        );
    }
}
