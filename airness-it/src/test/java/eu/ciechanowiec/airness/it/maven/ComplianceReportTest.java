package eu.ciechanowiec.airness.it.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.ConsumerSteps;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.Harness;
import eu.ciechanowiec.airness.it.NpmRegistry;
import eu.ciechanowiec.airness.it.PomEdits;
import java.nio.file.Files;
import java.util.List;
import java.util.Optional;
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

    private static final String CHECK = "compliance-report-check.py";
    private static final String COMPLIANCE = "target/compliance";
    private static final String EXTENDED = "-Pextended";
    private static final String COMPLETE = "airness:module-complete";
    private static final String WEB = "plugin-vulnerability/report-web";

    // The TypeScript module of the mixed reactor: the pure library fixture on airness-parent-node, scanned against
    // the same local advisory feed as the root, with installed packages ignored as a consumer's managed node block
    // ignores them, so the report's tree fingerprint describes the committable tree.

    @Test
    void currentLicenseScannerAndSbomEvidenceProducesBothFormats() {
        assertEquals(0, Run.REPORT.status(), Run.REPORT::toString);
    }

    @Test
    void closingRunsOnceInTheModuleThatCompletesTheBuild() {
        assertEquals(
            1, Run.REPORT.count("Every module of this build is complete; closing runs here"), Run.REPORT::toString
        );
    }

    @Test
    void theReportEmbedsTheEvaluatedToolInventoryAndSourceIdentity() {
        assertEquals(0, Run.PATCHED.status(), Run.PATCHED::toString);
    }

    @Test
    void theMixedMonorepoGetsOneSbomOfItsMavenAndNpmPackagesAndThePinnedNode() {
        assertEquals(0, Run.MIXED.status(), Run.MIXED::toString);
    }

    @Test
    void aSelectedModuleCanPublishADraftReactorReport() {
        assertEquals(0, Run.PARTIAL.status(), Run.PARTIAL::toString);
    }

    @Test
    void theRootReportIdentifiesAPartialReactor() {
        assertTrue(
            ConsumerSteps.anyLineMatches(Run.PARTIAL_REPORT, "Partial build: only some of the"),
            Run.PARTIAL::toString
        );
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
    void skippedVerificationProducesNoReportPair() {
        assertFalse(Files.exists(Run.CONSUMER.directory().resolve(COMPLIANCE)), Run.SKIPPED::toString);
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

        private static final Consumer CONSUMER = frontend(reactor(PluginVulnerabilityFixtures.scanned()));
        private static final Execution REPORT = evidence("compliance_report", "-T2");
        private static final Execution PATCHED = CONSUMER.check(
            "compliance_check_patched", CHECK, CONSUMER.directory().toString(), "patched"
        );
        private static final Execution MIXED = CONSUMER.check(
            "compliance_check_mixed", CHECK, CONSUMER.directory().toString(), "mixed", Harness.version()
        );
        private static final Execution PARTIAL = evidence("compliance_partial", "-pl", "report-first");
        private static final String COMMIT = CONSUMER.run(
            "compliance_commit", List.of("git", "rev-parse", "--short=12", "HEAD")
        ).lines().getFirst();
        private static final Optional<String> PARTIAL_REPORT = CONSUMER.read(
            COMPLIANCE + "/oss-compliance-report-consumer-" + COMMIT + ".html"
        );
        private static final Execution STALE = CONSUMER.maven(
            "compliance_stale", EXTENDED, "airness:tree-snapshot", COMPLETE
        );
        private static final Execution SKIPPED = CONSUMER.delete(COMPLIANCE)
            .maven("compliance_skipped", EXTENDED, "-DskipTests", COMPLETE);

        // The root becomes the aggregator of two plain modules, each inheriting it.
        private static Consumer reactor(Consumer root) {
            return root.write("report-first/pom.xml", module("report-first"))
                .write("report-second/pom.xml", module("report-second"))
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
                    EXTENDED, "-Dairness.enforce=false", "airness:tree-snapshot", "install:help", "shade:help",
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
