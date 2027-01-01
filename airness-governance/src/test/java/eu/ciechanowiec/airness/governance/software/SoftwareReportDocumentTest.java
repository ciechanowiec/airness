package eu.ciechanowiec.airness.governance.software;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.report.LicenseClass;
import eu.ciechanowiec.airness.governance.report.ReportSeverity;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class SoftwareReportDocumentTest {

    private static final Pattern TARGET = Pattern.compile("xref:#([^\\[]+)\\[");
    private static final Pattern ANCHOR = Pattern.compile("\\[\\[([^\\]]+)]]");

    @Test
    void leadsEveryLinkToOneExistingPlace() {
        assertAll(
            Stream.of(
                SoftwareReports.bare(), SoftwareReports.library(), SoftwareReports.troubled(), SoftwareReports.fleet()
            ).map(report -> () -> assertLinked(document(report)))
        );
    }

    private static void assertLinked(String document) {
        List<String> anchors = found(ANCHOR, document);
        Set<String> targets = Set.copyOf(found(TARGET, document));
        assertEquals(List.of(), targets.stream().filter(target -> !anchors.contains(target)).sorted().toList());
        assertEquals(anchors.size(), Set.copyOf(anchors).size(), "an anchor stands once");
        assertFalse(document.contains("${"), "every value is filled in");
    }

    @Test
    void describesAProjectWithoutComponentsOrImages() {
        assertStates(
            SoftwareReports.bare(), "+tiny-tool+ contains no third-party software xref:#component[components].",
            "All checked xref:#component[components] have xref:#licenses[an allowed license].",
            "the software on which +tiny-tool+ runs, such as the operating system,",
            "found none that affects +tiny-tool+.",
            "The search returned no xref:#vulnerability[vulnerabilities]."
        );
        assertLacks(SoftwareReports.bare(), "container image", "License Obligations", "awaiting", "== License Texts");
    }

    @Test
    void explainsAChoiceOfLicensesAndMissingTextsOfALibrary() {
        assertStates(
            SoftwareReports.library(), "and the https://dev.java[Java^] runtime",
            "If one of these licenses is permissive, the xref:#component[component] counts as permissive.",
            "`+EPL-2.0+` or `+Apache-2.0+`", "== Missing License Texts",
            "https://central.sonatype.com/artifact/org.sample/parser/2.0[`+2.0+`^]", "| Yes | Not required",
            "None of the included xref:#component[components] contains its license text.",
            "in `+parser.js+`. The database describes", "| Low | Not determined |",
            "in `+inner 5.5+`, which is part of xref:#component-3[`+kit+`]. The database contains",
            "| High | Development"
        );
        assertLacks(SoftwareReports.library(), "A gold bar", "The word _and_");
    }

    @Test
    void statesEveryTroubleAndThatTheBuildFails() {
        assertStates(
            SoftwareReports.troubled(), "The report is a draft. The examined source code contained changes.",
            "xref:#refused-licenses[One component] has a license that isn't allowed.",
            "xref:#open[one known vulnerability] requires a fix. The databases state no severity for it.",
            "xref:#awaiting[One known vulnerability] in the xref:#container-image[container image] remains open",
            "fails because of the license that isn't allowed and the xref:#vulnerability[vulnerability] that requires",
            "The license of the component xref:#component-6[`+runtime+`] isn't stated",
            "One xref:#development-components[development tool] isn't compared",
            "The database contains no description.", "| Dynamic analysis |", "| Accessibility |", "| Access control |",
            "runs without administrator privileges",
            "one xref:#included-components[included component] without a stated"
        );
    }

    @Test
    void writesValuesAndLicenseTextsSoThatTheyFormatNothing() {
        assertStates(
            SoftwareReports.troubled(), "pass:[<code>left&#124;pad&#43;plus</code>]",
            "pass:[<code>Copyright 2026 A &#124; B</code>]", "A &#42;flaw&#42;.",
            "A tool&#58; see https://example.org/a&#95;b[example.org^], &#35;1.",
            ".....\nPermission is granted.\n....\n\\include::x[]\n.....\n"
        );
    }

    @Test
    void tellsTheImagesOfAProjectApart() {
        assertStates(
            SoftwareReports.fleet(), "The xref:#build[build] creates two container images of +Freight Desk+.",
            "| `+web/Dockerfile+` | `+node:26-alpine+` | 1", "| All\n",
            "`+node:26-alpine+`, but the latest base image doesn't contain it. No fix has been published for the base "
                + "image `+eclipse-temurin:25-jre-alpine+` and xref:#component[components] that don't come from a base",
            "because no update contains a fix. The highest severity stated by the databases is critical.",
            "the xref:#build[build] accepts the vulnerability until 30 days after it became public.",
            "The licenses of the following components aren't stated and have to be determined first:\n+\n[",
            "Two xref:#development-components[development tools] aren't compared", "Any other component is updated on"
        );
    }

    @Test
    void separatesTheReasonsOfAnAcceptedVulnerability() {
        assertStates(
            SoftwareReports.fleet(), "doesn't affect +Freight Desk+ through the following",
            "The reason, documented on 13 October 2026, is the following:",
            "documented on 13 October 2026 for xref:#component-1[`+kit+`]:"
        );
    }

    @Test
    void claimsNoResultOfChecksNobodyEnforced() {
        assertStates(
            SoftwareReports.fleet(),
            "The report is a draft for the following reasons:", ".. only some modules were built,",
            ".. the xref:#build[build] didn't fail on errors.",
            "The report contains no results of the security checks of +Freight Desk+",
            "The report contains no results of the quality checks of the source code"
        );
        assertLacks(SoftwareReports.fleet(), "| Passed", "passed the");
    }

    @Test
    void printsEveryNameAsItIsAndLinksNoWordOfIt() {
        for (
            String name : List.of("Jetty :: Project", "C++ Parser", "A|B", "Foo & Co.", "[Beta] *Shop* {x}", "a_b_c #1")
        ) {
            assertNamed(name, "pass:[");
        }
        assertNamed("UI Components", "+UI Components+");
        assertNamed("Shop, Inc.", "+Shop, Inc.+");
    }

    private static void assertNamed(String name, String markup) {
        SoftwareReport bare = SoftwareReports.bare();
        String document = document(
            new SoftwareReport(
                new SoftwareProject(name, "A tool.", "1.0", "Ada", "a@b.org"), bare.components(), bare.licenses(),
                bare.images(), bare.findings(), bare.source(), bare.evidence()
            )
        );
        assertTrue(document.contains("= " + markup), document);
        assertFalse(document.contains(name) && !document.contains('+' + name + '+'), name);
    }

    @Test
    void tellsWhichToolsAnImageShips() {
        SoftwareReport fleet = SoftwareReports.fleet();
        SoftwareReport report = new SoftwareReport(
            fleet.project(), Stream.concat(
                fleet.components().stream(), Stream.of(
                    SoftwareReports.judged(
                        SoftwareReports.component("undici", "8.0", ComponentGroup.IMAGE, "MIT"),
                        LicenseClass.PERMISSIVE, SoftwareReports.WEB
                    )
                )
            ).toList(), fleet.licenses(), fleet.images(), fleet.findings(), fleet.source(), fleet.evidence()
        );
        assertStates(report, "One of them also serves as a", "Only the one that also serves as a");
        assertLacks(fleet, "also serve");
    }

    @Test
    void linksAFindingWithoutADatabaseEntryNowhere() {
        SoftwareReport bare = SoftwareReports.bare();
        SoftwareFinding finding = new SoftwareFinding(
            "jquery issue: 11974", "", ReportSeverity.LOW, "", SoftwareFinding.Status.OPEN,
            List.of(SoftwareReports.awaiting("", false, "kit")), Map.of()
        );
        SoftwareReport report = new SoftwareReport(
            bare.project(), bare.components(), bare.licenses(), List.of(), List.of(finding), bare.source(),
            bare.evidence()
        );
        assertLinked(document(report));
        assertStates(report, ". [[open-jquery-issue-11974]]`+jquery issue: 11974+`, severity low");
    }

    @Test
    void judgesNoSectionByWhatTheProjectAndTheDatabasesFillItWith() {
        String settings = SoftwareReportDocument.files(SoftwareReports.bare(), "1.0.0")
            .getOrDefault(".adocent/adocent.yaml", "");
        for (
            String rule : List.of(
                "Readability.ParagraphSentences", "Structure.DominantSubsection", "Structure.SectionBodyLength",
                "LanguageTool.DATE_NEW_YEAR"
            )
        ) {
            assertTrue(settings.contains("\n  " + rule + ": off\n"), settings);
        }
    }

    @Test
    void namesTheContainerOfTheDevelopmentEnvironmentWhenNoImageIsBuilt() {
        SoftwareReport bare = SoftwareReports.bare();
        SoftwareReport report = new SoftwareReport(
            bare.project(), bare.components(), bare.licenses(), List.of(), SoftwareReports.fleet().findings().subList(
                1, 2
            ),
            bare.source(), bare.evidence()
        );
        assertStates(
            report, "in the development environment remains open", "in the container that provides the development",
            "in `+runtime+` of the base image `+eclipse-temurin:25-jre-alpine+`. No fix has been published."
        );
    }

    @Test
    void writesTheFilesAdocentNeedsBesideTheDocument() {
        Map<String, String> files = SoftwareReportDocument.files(SoftwareReports.troubled(), "1.0.0");
        String settings = files.getOrDefault(".adocent/adocent.yaml", "");
        assertAll(
            () -> assertTrue(settings.startsWith("version: 1.0.0\n"), settings),
            () -> assertTrue(settings.contains("    :revnumber: 3 January 2027\n    :revdate: 2.4.0\n"), settings),
            () -> assertFalse(files.getOrDefault(".adocent/vocabulary.txt", "").contains("Harbor")),
            () -> assertTrue(files.containsKey(".adocent/resources/visuals/licenses.svg")),
            () -> assertFalse(
                SoftwareReportDocument.files(SoftwareReports.bare(), "1.0.0")
                    .containsKey(".adocent/resources/visuals/licenses.svg"), "nothing included, nothing drawn"
            )
        );
    }

    private static void assertStates(SoftwareReport report, String... statements) {
        String document = document(report);
        assertAll(
            Stream.of(statements)
                .map(statement -> () -> assertTrue(document.contains(statement), statement + "\n\n" + document))
        );
    }

    private static void assertLacks(SoftwareReport report, String... statements) {
        String document = document(report);
        assertAll(Stream.of(statements).map(statement -> () -> assertFalse(document.contains(statement), statement)));
    }

    private static String document(SoftwareReport report) {
        return SoftwareReportDocument.files(report, "1.0.0").getOrDefault(SoftwareReportDocument.DOCUMENT, "");
    }

    private static List<String> found(Pattern pattern, String document) {
        return pattern.matcher(document).results().map(match -> match.group(1)).collect(Collectors.toList());
    }
}
