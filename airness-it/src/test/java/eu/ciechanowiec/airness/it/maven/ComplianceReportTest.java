package eu.ciechanowiec.airness.it.maven;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.ConsumerSteps;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.Harness;
import eu.ciechanowiec.airness.it.NpmRegistry;
import eu.ciechanowiec.airness.it.PomEdits;
import java.nio.file.Files;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

/**
 * Reuses the real, local advisory feed and patched tool graph of the scanner fixture. The reactor is a mixed
 * monorepo: a Java root, two plain modules and a TypeScript module on airness-parent-node, so the one report and the
 * one SBOM that closing writes carry the Maven and the npm evidence together.
 */
@Tag("maven")
@ResourceLock("maven")
class ComplianceReportTest {

    private static final String COMPLIANCE = "target/compliance";
    private static final String FIRST = "report-first";
    private static final String SECOND = "report-second";
    private static final String NODE_PROJECT = "pkg:npm/fixture-library";
    private static final String TOOL = "log4j-core";
    private static final String LICENSES = "licenses";
    private static final String BUILD_USE = " / build / ";
    private static final String EXTENDED = "-Pextended";
    private static final String COMPLETE = "airness:module-complete";
    private static final String WEB = "plugin-vulnerability/report-web";

    // The TypeScript module of the mixed reactor: the pure library fixture on airness-parent-node, scanned against
    // the same local advisory feed as the root, with installed packages ignored as a consumer's managed node block
    // ignores them, so the report's tree fingerprint describes the committable tree.

    @Test
    void currentLicenseScannerAndSbomEvidenceProducesTheReport() {
        assertEquals(0, Run.REPORT.status(), Run.REPORT::toString);
    }

    @Test
    void closingRunsOnceInTheModuleThatCompletesTheBuild() {
        assertEquals(
            1, Run.REPORT.count("Every module of this build is complete; closing runs here"), Run.REPORT::toString
        );
    }

    @Test
    void theReportAndItsSbomNameTheirCommit() {
        Run.PUBLISHED.assertPairOfItsCommit();
    }

    @Test
    void theSbomHoldsTheEvaluatedToolInventory() {
        List<JsonNode> tools = Run.PUBLISHED.sbom().components().stream()
            .filter(component -> TOOL.equals(component.path("name").asText())).toList();
        assertTrue(
            tools.stream().filter(tool -> "2.26.1".equals(version(tool)))
                .anyMatch(tool -> !tool.path(LICENSES).isEmpty()),
            () -> "the evaluated plugin override and its declared license: " + tools
        );
        assertTrue(
            tools.stream().noneMatch(tool -> "2.14.1".equals(version(tool))),
            () -> "the report retained a replaced tool version: " + tools
        );
        assertTrue(uses(tools).anyMatch(use -> use.contains(BUILD_USE)), "the SBOM names the tool's Maven use");
    }

    @Test
    void theReactorPublishesOneReportOfAllItsModules() {
        Set<String> names = Run.PUBLISHED.sbom().names();
        assertTrue(names.containsAll(Set.of("consumer", FIRST, SECOND, "report-web")), names::toString);
        assertEquals(
            List.of(), Stream.of(FIRST, SECOND, "report-web").filter(Run.PUBLISHED::publishedBy).toList(),
            "a reactor module published a report of its own"
        );
    }

    @Test
    void theMixedMonorepoGetsOneSbomOfItsMavenAndNpmPackages() {
        List<JsonNode> components = Run.PUBLISHED.sbom().components();
        Set<String> references = components.stream().map(component -> component.path("bom-ref").asText())
            .collect(Collectors.toUnmodifiableSet());
        List<String> web = Run.PUBLISHED.sbom()
            .dependencies(reference -> reference.startsWith("org.sample:report-web:"));
        assertAll(
            () -> assertEquals(1, purls("pkg:npm/%40airness/node@" + Harness.version()).size(), "@airness/node"),
            () -> assertTrue(references.contains(NODE_PROJECT), "the node project the npm packages belong to"),
            () -> assertEquals(components.size(), references.size(), "a component is listed twice"),
            () -> assertTrue(web.contains(NODE_PROJECT), () -> "the TypeScript module joins its node project: " + web)
        );
    }

    @Test
    void theSbomListsThePinnedToolchain() {
        assertAll(
            () -> assertFalse(purls("pkg:generic/toolchain/node@").isEmpty(), "the pinned Node"),
            () -> assertFalse(purls("pkg:npm/%40pnpm/exe.").isEmpty(), "the pinned pnpm")
        );
        for (String tool : List.of("openjdk", "maven", "jq")) {
            List<JsonNode> listed = purls("pkg:generic/toolchain/" + tool + "@");
            assertEquals(1, listed.size(), () -> tool + " is listed once: " + listed);
            assertFalse(listed.getFirst().path("hashes").isEmpty(), () -> tool + " has its checksum: " + listed);
            assertFalse(listed.getFirst().path(LICENSES).isEmpty(), () -> tool + " has its license: " + listed);
        }
    }

    @Test
    void theSbomSaysWhatEachNpmPackageIsUsedFor() {
        List<String> pnpm = uses(purls("pkg:npm/%40pnpm/exe.")).toList();
        List<String> packages = uses(purls("pkg:npm/")).filter(use -> !use.contains(BUILD_USE)).toList();
        assertFalse(pnpm.isEmpty() || packages.isEmpty(), "the SBOM lists pnpm and the npm packages");
        assertTrue(pnpm.stream().allMatch(use -> use.contains(BUILD_USE)), () -> "pnpm is a build tool: " + pnpm);
        assertTrue(
            packages.stream().allMatch(use -> use.contains(" / production / ") || use.contains(" / development / ")),
            () -> "each package says whether the product ships it: " + packages
        );
    }

    @Test
    void adocentFindsNoErrorInTheTextOfTheReport() {
        assertFalse(Run.REPORT.matches("adocent found the errors"), Run.REPORT::toString);
        assertFalse(Run.PARTIAL.matches("adocent found the errors"), Run.PARTIAL::toString);
    }

    @Test
    void aSelectedModuleCanPublishADraftReactorReport() {
        assertEquals(0, Run.PARTIAL.status(), Run.PARTIAL::toString);
    }

    @Test
    void aPartialReactorReplacesTheReportOfTheCompleteOne() {
        Run.PARTIAL_REPORT.assertPairOfItsCommit();
        assertFalse(Run.PARTIAL_REPORT.sbom().names().contains(SECOND), Run.PARTIAL::toString);
    }

    @Test
    void aNewInvocationRefusesEarlierScannerAndLicenseEvidence() {
        assertEquals(1, Run.STALE.status(), Run.STALE::toString);
    }

    @Test
    void staleEvidenceNamesRegenerationAsTheRepair() {
        assertTrue(Run.STALE.matches("evidence predates this Maven invocation"), Run.STALE::toString);
    }

    @Test
    void aSkippedBuildProducesNoNewVerdict() {
        assertEquals(0, Run.SKIPPED.status(), Run.SKIPPED::toString);
    }

    @Test
    void skippedVerificationProducesNoReport() {
        assertFalse(Files.exists(Run.CONSUMER.directory().resolve(COMPLIANCE)), Run.SKIPPED::toString);
    }

    private static String version(JsonNode component) {
        return component.path("version").asText();
    }

    private static Stream<String> uses(List<JsonNode> components) {
        return components.stream().flatMap(component -> component.path("properties").valueStream())
            .filter(property -> "airness:use".equals(property.path("name").asText()))
            .map(property -> property.path("value").asText());
    }

    // The components of the SBOM whose package URL starts with a text.
    private static List<JsonNode> purls(String start) {
        return Run.PUBLISHED.sbom().components().stream()
            .filter(component -> component.path("purl").asText().startsWith(start)).toList();
    }

    /**
     * The builds every test reads, on the scanner fixture after both of its scans, run once, when the first test
     * reaches them.
     */
    private static final class Run {

        private static final String WEB_POM = """
            <?xml version="1.0" encoding="UTF-8"?>
            <project xmlns="http://maven.apache.org/POM/4.0.0">
                <modelVersion>4.0.0</modelVersion>

                <parent>
                    <groupId>eu.ciechanowiec</groupId>
                    <artifactId>airness-parent-node</artifactId>
                    <version>@AIRNESS_VERSION@</version>
                    <relativePath/>
                </parent>

                <groupId>org.sample</groupId>
                <artifactId>report-web</artifactId>
                <version>1.0.0</version>
                <packaging>pom</packaging>

                <properties>
                    <airness.package.root>org.sample</airness.package.root>
                </properties>

                <build>
                    <plugins>
                        <plugin>
                            <groupId>org.owasp</groupId>
                            <artifactId>dependency-check-maven</artifactId>
                            <configuration>
                                <dataDirectory>${project.build.directory}/advisory-database</dataDirectory>
                                <nvdDatafeedUrl>file://${maven.multiModuleProjectDirectory}/feed/nvdcve-{0}.json.gz\
            </nvdDatafeedUrl>
                                <nvdValidForHours>24</nvdValidForHours>
                                <suppressionFiles combine.self="override"/>
                                <hostedSuppressionsEnabled>false</hostedSuppressionsEnabled>
                                <knownExploitedEnabled>false</knownExploitedEnabled>
                                <retireJsAnalyzerEnabled>false</retireJsAnalyzerEnabled>
                                <centralAnalyzerEnabled>false</centralAnalyzerEnabled>
                                <formats>
                                    <format>JSON</format>
                                </formats>
                            </configuration>
                        </plugin>
                    </plugins>
                </build>
            </project>
            """;

        private static final String FILTER_TEST = """
            include "greeting"; greeting
            {"name":"Ada"}
            "Hello, Ada"
            """;

        private static final Consumer CONSUMER = frontend(reactor(PluginVulnerabilityFixtures.scanned()));
        private static final Execution REPORT = evidence("compliance_report", "-T2");
        private static final ComplianceReport PUBLISHED = ComplianceReport.of(
            CONSUMER, "compliance-published", FIRST, SECOND, "report-web"
        );
        private static final Execution PARTIAL = evidence("compliance_partial", "-pl", FIRST);
        private static final ComplianceReport PARTIAL_REPORT = ComplianceReport.of(CONSUMER, "compliance-partial");
        private static final Execution STALE = CONSUMER.maven(
            "compliance_stale", EXTENDED, "airness:tree-snapshot", COMPLETE
        );
        private static final Execution SKIPPED = CONSUMER.delete(COMPLIANCE)
            .maven("compliance_skipped", EXTENDED, "-DskipTests", COMPLETE);

        // The root becomes the aggregator of two plain modules, each inheriting it.
        private static Consumer reactor(Consumer root) {
            return root.write(FIRST + "/pom.xml", module(FIRST))
                .write(SECOND + "/pom.xml", module(SECOND))
                .write("filters/greeting.jq", "def greeting: \"Hello, \" + .name;\n")
                .write("filters/greeting.jqtest", FILTER_TEST)
                .edit(
                    "pom.xml", pom -> pom.replace(
                        "</project>",
                        "<packaging>pom</packaging><modules><module>report-first</module><module>report-second</module>"
                            + "</modules></project>"
                    )
                );
        }

        @SneakyThrows
        private static Consumer frontend(Consumer root) {
            Consumer web = Consumer.empty(WEB).copyFrom(Harness.fixture("node-library"), ".").version("package.json");
            NpmRegistry.shared().install(web);
            root.write(".gitignore", root.read(".gitignore").orElse("") + "node_modules/\n");
            web.write("pom.xml", PomEdits.ownMetadata(WEB_POM, "report-web"));
            return root.edit(
                "pom.xml", pom -> ConsumerSteps.replaceFirst(
                    pom, "<module>report-second</module>", "<module>report-second</module><module>report-web</module>"
                )
            );
        }

        private static Execution evidence(String id, String... selection) {
            String[] arguments = Stream.concat(
                Stream.of(selection),
                Stream.of(
                    EXTENDED, "-Dairness.enforce=false", "airness:tree-snapshot", "airness:jq", "install:help",
                    "shade:help",
                    "download:help", "assembly:help", "build-helper:help", "failsafe:help", "airness:plugin-inputs",
                    "license:add-third-party@airness-license-evidence", "cyclonedx:makeBom",
                    "airness:node-gate@node-gate-wiring", "airness:node-gate@node-gate-npm-inventory",
                    "airness:node-gate@node-gate-npm-sbom", "org.owasp:dependency-check-maven:check", COMPLETE
                )
            ).toArray(String[]::new);
            return CONSUMER.maven(id, arguments);
        }

        private static String module(String name) {
            return "<project xmlns=\"http://maven.apache.org/POM/4.0.0\">"
                + "<modelVersion>4.0.0</modelVersion><parent>"
                + "<groupId>org.sample</groupId><artifactId>consumer</artifactId><version>9.4.2</version>"
                + "</parent><artifactId>" + name + "</artifactId><packaging>pom</packaging></project>\n";
        }
    }
}
