package eu.ciechanowiec.airness.governance.software;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.report.LicenseClass;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Whatever a component or its license file holds, it can't hide another component, lead the links of the report
 * elsewhere, or hold up the build.
 */
class HostileReportTest {

    private static final Pattern DIRECTIVE = Pattern.compile("(?m)^(?:include|ifdef|ifndef|ifeval|endif)::");
    private static final Pattern LINK = Pattern.compile("xref:#[^\\[]+");
    private static final Duration PATIENCE = Duration.ofSeconds(20);
    private static final String FIRST = "a";
    private static final int MANY = 100_000;

    @Test
    void hidesNoComponentBehindADirective() {
        for (
            String value : List.of(
                "ifdef::x[]", "ifndef::doctitle[]", "ifeval::[1 == 2]", "include::/etc/hosts[]", "endif::[]"
            )
        ) {
            assertListsAll(value);
        }
    }

    private static void assertListsAll(String directive) {
        for (String gap : List.of("\n", "\r\n", "\r")) {
            String value = "MIT" + gap + directive + gap + "x";
            String document = document(
                List.of(
                    shipped("aaa", value, value), shipped("hidden", "6.6.6", "GPL-3.0-only"),
                    shipped("zzz", "1.0", "MIT\nendif::[]\nx")
                ), List.of(new LicenseFile("aaa", value, "Copyright 2020 " + value + "\n\n" + value))
            );
            assertEquals(directives(document(List.of(), List.of())), directives(document), document);
            assertTrue(document.contains("`+hidden+`"), document);
        }
    }

    @Test
    void readsNoStructureInALicenseText() {
        String text
            = "Terms\n\n[[license-texts]]\n== A\n\n[[component-list]]\n=== B\n\nxref:#x[y]\n[[weak-copyleft-license]]";
        String mark = new AsciiDocText().place(2);
        String document = document(
            List.of(component(FIRST), component("b")),
            List.of(new LicenseFile(FIRST, FIRST, text), new LicenseFile("b", "b", "Other terms " + mark))
        );
        assertTrue(document.contains("\n" + text + "\n"), document);
        assertTrue(document.contains("\nOther terms " + mark + "\n"), "a forged mark is text like any other");
        assertEquals(
            links(
                document(
                    List.of(component(FIRST), component("b")), List.of(
                        new LicenseFile(FIRST, FIRST, "Terms"), new LicenseFile("b", "b", "Other terms")
                    )
                )
            ), links(document.replace("xref:#x[y]", ""))
        );
    }

    @Test
    void readsALongLicenseTextInOnePass() {
        for (
            String value : List.of(
                " \n", "Copyright 2020 x\n", "a line of words that ends with a hyphen-\n", "[[a\n", "\n", "1. \n"
            )
        ) {
            assertReadsQuickly(value);
        }
    }

    private static void assertReadsQuickly(String line) {
        String text = "Start\n" + line.repeat(MANY) + "end";
        assertTimeoutPreemptively(
            PATIENCE, () -> assertTrue(
                document(List.of(component(FIRST)), List.of(new LicenseFile(FIRST, FIRST, text))).contains("end\n....")
            )
        );
    }

    @Test
    void readsALongLicenseNameInOnePass() {
        assertTimeoutPreemptively(
            PATIENCE, () -> assertEquals(
                "`+MIT x+`", new AsciiDocText().licenses("MIT" + " ".repeat(MANY) + "x")
            )
        );
    }

    private static long directives(String document) {
        return DIRECTIVE.matcher(document).results().count();
    }

    private static List<String> links(String document) {
        return LINK.matcher(document).results().map(MatchResult::group).toList();
    }

    private static SoftwareComponent component(String name) {
        return SoftwareReports.component(name, "1.0", ComponentGroup.INCLUDED, "MIT");
    }

    private static SoftwareComponent shipped(String name, String version, String license) {
        return SoftwareReports.judged(
            SoftwareReports.component(name, version, ComponentGroup.IMAGE, license), LicenseClass.NOT_JUDGED,
            SoftwareReports.WEB
        );
    }

    private static String document(List<SoftwareComponent> components, List<LicenseFile> files) {
        SoftwareReport base = SoftwareReports.troubled();
        Map<String, SoftwareComponent> all = new LinkedHashMap<>();
        Stream.concat(components.stream(), Stream.of(shipped("busybox", "1", "MIT"), component("aaa")))
            .forEach(entry -> all.putIfAbsent(entry.reference(), entry));
        Map<String, String> written = SoftwareReportDocument.files(
            new SoftwareReport(
                base.project(), List.copyOf(all.values()), new SoftwareReport.Licenses(
                    base.licenses().policy(), SharedLicenses.of(files)
                ),
                base.images(), List.of(), base.source(), base.evidence()
            ), "1.0.0"
        );
        return Objects.requireNonNull(written.get(SoftwareReportDocument.DOCUMENT));
    }
}
