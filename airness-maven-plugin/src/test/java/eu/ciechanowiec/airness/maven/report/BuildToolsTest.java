package eu.ciechanowiec.airness.maven.report;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.Repository;
import eu.ciechanowiec.airness.governance.report.ReportPackage;
import eu.ciechanowiec.airness.governance.report.ReportUse;
import eu.ciechanowiec.airness.maven.report.evidence.OsvStub;
import eu.ciechanowiec.airness.maven.toolchain.manifest.ToolchainManifest;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.apache.maven.model.Plugin;
import org.apache.maven.model.PluginExecution;
import org.apache.maven.project.MavenProject;
import org.junit.jupiter.api.Test;

/**
 * The JDK, Maven and the tools a build ran as containers are listed as build tools, by what pins them and under their
 * real
 * licenses, and only the JDK and Maven are looked up.
 */
class BuildToolsTest {

    private static final Pattern PINNED = Pattern.compile(
        "(?<=[.]image>|\"browserImage\": \")[^<\"$]+@sha256:[0-9a-f]{64}"
    );
    private static final String OWNER = "shop";
    private static final String DIGEST = "sha256:" + "a".repeat(64);
    private static final ToolchainManifest MANIFEST = new ToolchainManifest(
        Map.of(
            "jdk.version", "25.0.5.1+2", "jdk.license", "GPL-2.0-only WITH Classpath-exception-2.0",
            "jdk.sha256.linux-x64", "c".repeat(64),
            "maven.version", "3.10.3", "maven.license", "Apache-2.0", "maven.sha256", "d".repeat(64),
            "jq.version", "1.8.2", "jq.license", "MIT AND ICU", "jq.sha256.linux-x64", "e".repeat(64)
        )
    );

    @Test
    void listsTheJdkAndMavenByTheirArchivesAndEachContainerToolByItsDigest() {
        List<ReportPackage> packages = tools(
            "hadolint/hadolint:v2.17.0@" + DIGEST, "ghcr.io/opentofu/opentofu:1.13.14@" + DIGEST,
            "mcr.microsoft.com/playwright:v1.66.1-resolute@" + DIGEST
        ).packages(OWNER);
        assertAll(
            () -> assertEquals(
                List.of(
                    "pkg:generic/toolchain/openjdk@25.0.5.1%2B2?checksum=sha256:" + "c".repeat(64),
                    "pkg:generic/toolchain/maven@3.10.3?checksum=sha256:" + "d".repeat(64),
                    "pkg:docker/hadolint/hadolint@v2.17.0?checksum=" + DIGEST,
                    "pkg:docker/opentofu/opentofu@1.13.14?checksum=" + DIGEST + "&repository_url=ghcr.io",
                    "pkg:docker/playwright@v1.66.1-resolute?checksum=" + DIGEST + "&repository_url=mcr.microsoft.com"
                ), packages.stream().map(ReportPackage::coordinate).toList()
            ),
            () -> assertEquals(
                List.of(
                    List.of("GPL-2.0-only WITH Classpath-exception-2.0"), List.of("Apache-2.0"),
                    List.of("GPL-3.0-only"), List.of("MPL-2.0"), List.of("Apache-2.0")
                ), packages.stream().map(ReportPackage::licenses).toList()
            ),
            () -> assertTrue(
                packages.stream().limit(2).allMatch(ReportPackage::judged), "the policy judges the JDK and Maven"
            ),
            () -> assertTrue(packages.stream().skip(2).noneMatch(ReportPackage::judged)),
            () -> assertTrue(
                packages.stream().allMatch(
                    entry -> List.of(new ReportUse(OWNER, ReportUse.BUILD, "Direct")).equals(entry.uses())
                )
            )
        );
    }

    @Test
    void listsAndLooksUpJqOnlyWhereTheBuildRanIt() {
        BuildTools filtering = new BuildTools(MANIFEST, "linux-x64", true, List.of(), module("root"));
        ReportPackage jq = filtering.packages(OWNER).getLast();
        try (OsvStub osv = new OsvStub()) {
            assertEquals(List.of(), filtering.findings(osv.scan()));
            assertAll(
                () -> assertEquals(
                    "pkg:generic/toolchain/jq@1.8.2?checksum=sha256:" + "e".repeat(64), jq.coordinate()
                ),
                () -> assertEquals(List.of("MIT AND ICU"), jq.licenses()),
                () -> assertTrue(jq.judged()),
                () -> assertTrue(osv.asked().contains("GIT https://github.com/jqlang/jq jq-1.8.2"), osv::toString),
                () -> assertEquals(2, tools().packages(OWNER).size(), "a build without filters runs no jq")
            );
        }
    }

    @Test
    void readsTheToolsTheGoalsRecorded() {
        List<MavenProject> reactor = List.of(module("root"));
        BuildTools none = BuildTools.of(RecordedTools.of(), reactor);
        BuildTools one = BuildTools.of(RecordedTools.of("hadolint/hadolint:v2.17.0@" + DIGEST), reactor);
        assertAll(
            () -> assertEquals(List.of(), none.images()),
            () -> assertFalse(none.filters()),
            () -> assertEquals(List.of("hadolint/hadolint:v2.17.0@" + DIGEST), one.images())
        );
    }

    @Test
    void looksUpTheJdkAndMavenButNoContainerTool() {
        try (OsvStub osv = new OsvStub()) {
            assertEquals(List.of(), tools("hadolint/hadolint:v2.17.0@" + DIGEST).findings(osv.scan()));
            assertEquals(
                List.of("Ubuntu:26.04:LTS openjdk-25 25.0.5.1+2-99", "Maven org.apache.maven:maven-core 3.10.3"),
                osv.asked()
            );
        }
    }

    @Test
    void refusesAnImageWithoutADigestOrARecordedLicense() {
        assertAll(
            () -> assertThrows(IllegalStateException.class, () -> tools("aquasec/trivy:0.77.0").packages(OWNER)),
            () -> assertThrows(IllegalStateException.class, () -> tools("example/kit:1@" + DIGEST).packages(OWNER))
        );
    }

    @Test
    void recordsALicenseForEveryContainerToolAirnessPins() {
        Path root = Path.of("..").toAbsolutePath().normalize();
        String[] pinned = Stream.of("pom.xml", "airness-node/package.json").map(root::resolve).map(Repository::read)
            .flatMap(text -> PINNED.matcher(text).results()).map(MatchResult::group).toArray(String[]::new);
        assertAll(
            () -> assertEquals(10, pinned.length, "nine scanners of the root pom and the browser image"),
            () -> assertEquals(pinned.length + 2, tools(pinned).packages(OWNER).size())
        );
    }

    @Test
    void namesTheModuleThatAnswersForTheJdkAndMavenWhicheverModulesTheBuildSelected() {
        MavenProject plain = module("aggregator");
        plain.setExecutionRoot(true);
        MavenProject first = scanning("first");
        MavenProject second = scanning("second");
        BuildTools aggregated = BuildTools.of(RecordedTools.of(), List.of(plain, first, second));
        second.setExecutionRoot(true);
        BuildTools rooted = BuildTools.of(RecordedTools.of(), List.of(first, second));
        assertAll(
            () -> assertEquals(
                first.getId(), aggregated.answers().getId(), "a root that scans nothing reads no document"
            ),
            () -> assertEquals(second.getId(), rooted.answers().getId(), "the root comes before the build order"),
            () -> assertEquals(second.getId(), rooted.owner(List.of(first, second))),
            () -> assertEquals(
                first.getId(), rooted.owner(List.of(first)), "a selected module lists the JDK and Maven instead"
            ),
            () -> assertEquals(plain.getId(), BuildTools.of(RecordedTools.of(), List.of(plain)).answers().getId())
        );
    }

    private static MavenProject scanning(String name) {
        PluginExecution execution = new PluginExecution();
        execution.addGoal("plugin-inputs");
        Plugin plugin = new Plugin();
        plugin.setGroupId("eu.ciechanowiec");
        plugin.setArtifactId("airness-maven-plugin");
        plugin.addExecution(execution);
        MavenProject project = module(name);
        project.getBuild().addPlugin(plugin);
        return project;
    }

    private static MavenProject module(String name) {
        MavenProject project = new MavenProject();
        project.setGroupId("org.sample");
        project.setArtifactId(name);
        project.setVersion("1.0");
        return project;
    }

    private static BuildTools tools(String... images) {
        return new BuildTools(MANIFEST, "linux-x64", false, List.of(images), module("root"));
    }
}
