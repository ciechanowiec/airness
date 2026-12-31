package eu.ciechanowiec.airness.maven.report;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.report.ReportAdvisory;
import eu.ciechanowiec.airness.governance.software.SoftwareImage;
import eu.ciechanowiec.airness.maven.NpmFixture;
import eu.ciechanowiec.airness.maven.image.ImageEvidence;
import eu.ciechanowiec.airness.maven.image.ImageLookups;
import eu.ciechanowiec.airness.maven.image.ImageSource;
import eu.ciechanowiec.airness.maven.report.evidence.ImageDocuments;
import eu.ciechanowiec.airness.maven.report.evidence.OsvAdvisory;
import eu.ciechanowiec.airness.maven.report.evidence.OsvStub;
import eu.ciechanowiec.airness.maven.report.evidence.ReportJson;
import eu.ciechanowiec.airness.maven.report.evidence.ReportModule;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import lombok.SneakyThrows;
import org.apache.maven.project.MavenProject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Every image a module's node projects built is looked up in OSV, its base and the base's releases are listed only
 * when a finding could be answered by one, and a failure names the release that answers it.
 */
class ImageReportInputsTest {

    private static final String FROM = "FROM ";
    private static final String BASE = "node:26.8.2-alpine@sha256:" + "a".repeat(64);
    private static final String TAG = "node:26.8.2-alpine";
    private static final String REBUILT = "node:26.8.2-alpine@sha256:" + "b".repeat(64);
    private static final String NEWER = "node:26.13.1-alpine@sha256:" + "c".repeat(64);
    private static final String OPENSSL = ImageDocuments.apk("libcrypto3", "openssl", "3.5.7-r0");
    private static final String PATCHED = ImageDocuments.apk("libcrypto3", "openssl", "3.5.8-r0");
    private static final String GLOB = ImageDocuments.npm("glob", "13.0.6");
    private static final String GLOB_QUERY = "pkg:npm/glob@13.0.6";
    private static final String OPENSSL_QUERY = "Alpine:v3.24 openssl 3.5.7-r0";
    private static final String CVE = "CVE-2026-14456";
    private static final String ADVISORY
        = """
            {"id": "%s", "published": "2026-11-01T10:00:00Z", "summary": "Heap overflow",
             "affected": [{"package": {"ecosystem": "Alpine:v3.24",
             "name": "openssl"}, "ranges": [{"type": "ECOSYSTEM",
             "events": [{"introduced": "0"}, {"fixed": "3.5.8-r0"}]}]}]}
            """
            .formatted(CVE);
    private static final String GLOB_ADVISORY = "{\"id\": \"GHSA-glob\", \"summary\": \"Path traversal\"}";
    private static final String ALPINE = "alpine";
    private static final String RELEASE = "3.24.1";
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 15);
    private static final Consumer<String> LOG = new ArrayList<String>()::add;

    @TempDir
    private Path directory;

    @Test
    void namesTheReleaseOfTheBaseThatShipsTheFixAndListsWhatNoReleaseAnswers() {
        MavenProject project = this.module(ImageDocuments.document(ALPINE, RELEASE, OPENSSL, GLOB));
        ListedImages docker = new ListedImages(
            Map.of(
                BASE, ImageDocuments.document(ALPINE, RELEASE, OPENSSL, GLOB),
                REBUILT, ImageDocuments.document(ALPINE, "3.24.4", PATCHED, GLOB),
                NEWER, ImageDocuments.document(ALPINE, "3.24.4", PATCHED, GLOB)
            ),
            Map.of(TAG, REBUILT, "node:26.13.1-alpine", NEWER)
        );
        try (
            OsvStub osv = new OsvStub().lists(OPENSSL_QUERY, CVE, ADVISORY).lists(
                GLOB_QUERY, "GHSA-glob", GLOB_ADVISORY
            )
        ) {
            ImageReportInputs images = ImageReportInputs.read(
                project, new ImageLookups(
                    osv.scan(), docker.images(), _ -> Optional.of("node:26.13.1-alpine"), TODAY, LOG
                )
            );
            List<ReportAdvisory> advisories = images.system();
            assertAll(
                () -> assertEquals(List.of(CVE), advisories.stream().map(ReportAdvisory::identity).toList()),
                () -> assertTrue(advisories.getFirst().open()),
                () -> assertEquals(1, images.documents().size()),
                () -> assertListsEveryPackage(images),
                () -> assertEquals(
                    List.of("GHSA-glob"),
                    Objects.requireNonNull(images.language().findings().get(this.directory.resolve("web"))).stream()
                        .map(
                            finding -> finding.advisory().identity()
                        ).toList()
                ),
                () -> assertEquals(
                    List.of(
                        project.getId() + " Dockerfile: replace FROM " + BASE + " with FROM " + REBUILT
                            + ", which ships the fix"
                            + " for " + CVE
                            + ". Upgrading packages inside the Dockerfile is refused; a newer release of the base"
                            + " is the repair."
                    ),
                    images.needed(advisories)
                ),
                () -> assertEquals(
                    List.of(BASE, REBUILT, NEWER), docker.listed(), "the base, then each release, is listed once"
                )
            );
        }
    }

    @Test
    void asksNothingOfDockerForAnImageWithoutFindings() {
        MavenProject project = this.module(ImageDocuments.document(ALPINE, RELEASE, OPENSSL, GLOB));
        ListedImages docker = new ListedImages(Map.of(), Map.of());
        try (OsvStub osv = new OsvStub()) {
            ImageReportInputs images = ImageReportInputs.read(
                project, new ImageLookups(osv.scan(), docker.images(), _ -> Optional.empty(), TODAY, LOG)
            );
            assertAll(
                () -> assertEquals(List.of(), images.system()),
                () -> assertEquals(List.of(), docker.listed()),
                () -> assertEquals(List.of(OPENSSL_QUERY, GLOB_QUERY), osv.asked())
            );
        }
    }

    @Test
    void accountsForAFixedBaseFindingWhenTheTagStillNamesTheBaseAndNoReleaseIsNewer() {
        MavenProject project = this.module(ImageDocuments.document(ALPINE, RELEASE, OPENSSL, GLOB));
        ListedImages docker = new ListedImages(
            Map.of(BASE, ImageDocuments.document(ALPINE, RELEASE, OPENSSL, GLOB)), Map.of(TAG, BASE)
        );
        List<String> log = new ArrayList<>();
        try (OsvStub osv = new OsvStub().lists(OPENSSL_QUERY, CVE, ADVISORY)) {
            ImageReportInputs images = ImageReportInputs.read(
                project, new ImageLookups(osv.scan(), docker.images(), _ -> Optional.empty(), TODAY, log::add)
            );
            assertAll(
                () -> assertTrue(images.system().getFirst().awaitingFix()),
                () -> assertEquals(List.of(), images.needed(images.system())),
                () -> assertEquals(
                    List.of(
                        "Awaiting a fix in the image of " + project.getId() + " web/Dockerfile: 1"
                            + " vulnerability (1 unrated) accepted for now, as the software report explains"
                    ),
                    log
                ),
                () -> assertEquals(
                    List.of(BASE), docker.listed(), "a tag that still names the base is no release to list"
                )
            );
        }
    }

    @Test
    void readsTheBuildsOwnPackagesWhereTheBaseIsWrittenWithAVariableOrWithoutADigest() {
        try (OsvStub osv = new OsvStub().lists(OPENSSL_QUERY, CVE, ADVISORY)) {
            MavenProject variable = this.module(
                ImageDocuments.document(ALPINE, RELEASE, OPENSSL), "FROM node:${NODE}\n"
            );
            ListedImages unread = new ListedImages(Map.of(), Map.of());
            ImageReportInputs owned = ImageReportInputs.read(
                variable, new ImageLookups(osv.scan(), unread.images(), _ -> Optional.empty(), TODAY, LOG)
            );
            MavenProject tagged = this.module(
                ImageDocuments.document(ALPINE, RELEASE, OPENSSL), "FROM node:26.8.2-alpine\n"
            );
            ListedImages rebuilt = new ListedImages(
                Map.of(
                    TAG, ImageDocuments.document(ALPINE, RELEASE, OPENSSL),
                    REBUILT, ImageDocuments.document(ALPINE, "3.24.4", PATCHED)
                ),
                Map.of(TAG, REBUILT)
            );
            ImageReportInputs moved = ImageReportInputs.read(
                tagged, new ImageLookups(osv.scan(), rebuilt.images(), _ -> Optional.empty(), TODAY, LOG)
            );
            assertAll(
                () -> assertEquals(List.of(), unread.listed(), "a base no default resolves is not pulled"),
                () -> assertTrue(
                    owned.needed(owned.system()).getFirst().contains("which the Dockerfile installs itself"),
                    "a package no base can be shown to hold is the build's own"
                ),
                () -> assertTrue(
                    moved.needed(moved.system()).getFirst().contains(
                        "replace FROM node:26.8.2-alpine with FROM " + REBUILT
                    ),
                    "a base pinned by its tag alone is pinned to the release that answers"
                )
            );
        }
    }

    @Test
    void readsNothingOfANodeProjectWhoseImageGateWroteNoResult() {
        MavenProject project = NpmFixture.module(this.directory, true);
        try (OsvStub osv = new OsvStub()) {
            ImageReportInputs images = ImageReportInputs.read(
                project, new ImageLookups(
                    osv.scan(), new ListedImages(Map.of(), Map.of()).images(), _ -> Optional.empty(), TODAY, LOG
                )
            );
            assertAll(
                () -> assertEquals(List.of(), images.documents()),
                () -> assertEquals(List.of(), osv.asked())
            );
        }
    }

    @Test
    void namesTheRepairsOfEveryModuleAsOneVerdict() {
        ReportModule shop = new ReportModule(
            "shop", List.of(), List.of(), Map.of(), List.of("replace FROM a", "replace FROM a"), List.of(), List.of()
        );
        ReportModule web = new ReportModule("web", List.of(), List.of(), Map.of());
        Findings findings = ImageReportInputs.repairs(List.of(shop, web));
        assertAll(
            () -> assertEquals(List.of("replace FROM a"), findings.offences()),
            () -> assertTrue(findings.headline().contains("upgrading packages inside a Dockerfile is refused"))
        );
    }

    @Test
    @SneakyThrows
    void draftsAReportWhoseNodeProjectHoldsADockerfileTheImageGateNeverListed() {
        ImageFixture.git(this.directory);
        Files.writeString(this.directory.resolve(".gitignore"), "node_modules/\ntarget/\n");
        MavenProject project = NpmFixture.module(this.directory, true);
        Files.createDirectories(this.directory.resolve("web/node_modules/kit"));
        Files.writeString(this.directory.resolve("web/node_modules/kit/Dockerfile"), "FROM scratch\n");
        assertEquals(
            List.of(), UnlistedImages.reasons(List.of(project)),
            "an installed package's file is not the project's"
        );
        Files.writeString(this.directory.resolve("web/deploy.Dockerfile"), FROM + BASE + '\n');
        List<String> unlisted = UnlistedImages.reasons(List.of(project));
        Path results = this.directory.resolve("target/airness/node/projects/web");
        assertEquals(
            List.of(
                "The components of the container image that `+web/deploy.Dockerfile+` creates are missing, because the"
                    + " build didn't examine the image."
            ), unlisted
        );
        Files.writeString(results.resolve(ImageEvidence.RESULT), "{\"status\": \"not-applicable\", \"evidence\": []}");
        assertEquals(unlisted, UnlistedImages.reasons(List.of(project)), "a skipped or refused image is missing too");
        list(results, "deploy.Dockerfile");
        assertEquals(List.of(), UnlistedImages.reasons(List.of(project)));
        Files.createDirectories(this.directory.resolve("web/shop"));
        Files.writeString(this.directory.resolve("web/shop/Dockerfile"), FROM + BASE + '\n');
        Files.createDirectories(this.directory.resolve("web/.devcontainer"));
        Files.writeString(this.directory.resolve("web/.devcontainer/Dockerfile"), FROM + BASE + '\n');
        List<String> member = UnlistedImages.reasons(List.of(project));
        assertEquals(1, member.size(), "one image listed doesn't answer for another");
        assertTrue(member.getFirst().contains("`+web/shop/Dockerfile+`"), member.getFirst());
    }

    @Test
    @SneakyThrows
    void judgesTheImageOfTheModulesOwnDockerfileAndReportsItsLanguageFindingsAsTheyStand() {
        ImageFixture.git(this.directory);
        Files.writeString(this.directory.resolve("Dockerfile"), FROM + BASE + '\n');
        Path results = Files.createDirectories(this.directory.resolve("target").resolve(ImageSource.MODULE_RESULTS));
        Files.writeString(results.resolve(ImageEvidence.RESULT), "{\"evidence\": [\"image-Dockerfile.json\"]}");
        ReportJson.write(
            results.resolve("image-Dockerfile.json"), ImageFixture.evidence(
                ImageDocuments.document(ALPINE, RELEASE, GLOB)
            )
        );
        MavenProject project = NpmFixture.module(this.directory, true);
        ListedImages docker = new ListedImages(
            Map.of(
                BASE, ImageDocuments.document(ALPINE, RELEASE, GLOB),
                REBUILT, ImageDocuments.document(ALPINE, RELEASE, GLOB)
            ),
            Map.of(TAG, REBUILT)
        );
        try (OsvStub osv = new OsvStub().lists(GLOB_QUERY, "GHSA-glob", GLOB_ADVISORY)) {
            ImageReportInputs images = ImageReportInputs.read(
                project, new ImageLookups(osv.scan(), docker.images(), _ -> Optional.empty(), TODAY, LOG)
            );
            assertAll(
                () -> assertEquals(
                    List.of("GHSA-glob"),
                    images.own().findings().stream().map(finding -> finding.advisory().identity()).toList(),
                    "no node project's allowlist answers for a module's own image"
                ),
                () -> assertEquals(List.of(), images.system()),
                () -> assertEquals(Map.of(), images.language().findings()),
                () -> assertEquals(
                    List.of(new SoftwareImage("Dockerfile", TAG)), images.shipped()
                )
            );
        }
    }

    @SneakyThrows
    private static void list(Path results, String dockerfile) {
        String name = "image-" + dockerfile + ".json";
        Files.writeString(results.resolve(ImageEvidence.RESULT), "{\"evidence\": [\"" + name + "\"]}");
        Map<String, Object> listed = new HashMap<>(
            ImageFixture.evidence(ImageDocuments.document(ALPINE, RELEASE, GLOB))
        );
        listed.put("dockerfile", dockerfile);
        ReportJson.write(results.resolve(name), listed);
    }

    @Test
    @SneakyThrows
    void draftsAReportWhoseModuleHoldsADockerfileTheClosingStepNeverListed() {
        ImageFixture.git(this.directory);
        Files.writeString(this.directory.resolve(".gitignore"), "target/\n");
        MavenProject project = NpmFixture.module(this.directory, true);
        Files.writeString(this.directory.resolve("Dockerfile"), FROM + BASE + '\n');
        List<String> unlisted = UnlistedImages.reasons(List.of(project));
        Path results = Files.createDirectories(this.directory.resolve("target").resolve(ImageSource.MODULE_RESULTS));
        list(results, "Dockerfile");
        assertAll(
            () -> assertEquals(
                List.of(
                    "The components of the container image that `+Dockerfile+` creates are missing, because the build"
                        + " didn't examine the image."
                ),
                unlisted
            ),
            () -> assertEquals(List.of(), UnlistedImages.reasons(List.of(project)))
        );
    }

    @Test
    void namesTheReleaseOfTheBaseThatRunsAFixedNodeForTheNodeTheImageRuns() {
        String query = "Bitnami node 26.8.2";
        String advisory = """
            {"id": "BIT-node-2026-1", "aliases": ["CVE-2026-1"], "summary": "Memory corruption",
             "affected": [{"package": {"ecosystem": "Bitnami", "name": "node"},
             "ranges": [{"type": "SEMVER", "events": [{"introduced": "0"}, {"fixed": "26.13.1"}]}]}]}
            """;
        JsonNode vulnerable = ImageDocuments.document(ALPINE, RELEASE, ImageDocuments.runtime("node", "26.8.2"));
        MavenProject project = this.module(vulnerable);
        ListedImages docker = new ListedImages(
            Map.of(
                BASE, vulnerable, NEWER,
                ImageDocuments.document(ALPINE, RELEASE, ImageDocuments.runtime("node", "26.13.1"))
            ), Map.of(TAG, BASE, "node:26.13.1-alpine", NEWER)
        );
        try (OsvStub osv = new OsvStub().lists(query, "BIT-node-2026-1", advisory)) {
            ImageReportInputs images = ImageReportInputs.read(
                project, new ImageLookups(
                    osv.scan(), docker.images(), _ -> Optional.of("node:26.13.1-alpine"), TODAY, LOG
                )
            );
            List<OsvAdvisory> found = Objects.requireNonNull(
                images.language().findings().get(this.directory.resolve("web"))
            );
            assertAll(
                () -> assertEquals("pkg:generic/node@26.8.2", found.getFirst().advisory().artifact()),
                () -> assertTrue(
                    images.needed(List.of(found.getFirst().advisory())).getFirst()
                        .contains("replace FROM " + BASE + " with FROM " + NEWER),
                    "a newer Node.js of the base is the repair"
                ),
                () -> assertTrue(
                    images.packages().stream().anyMatch(entry -> "pkg:generic/node@26.8.2".equals(entry.purl()))
                )
            );
        }
    }

    @Test
    @SneakyThrows
    void knowsWhetherEveryImageOfAModuleAndOfItsNodeProjectsWasListed() {
        ImageFixture.git(this.directory);
        Files.writeString(this.directory.resolve(".gitignore"), "target/\n");
        MavenProject project = NpmFixture.module(this.directory, true);
        assertTrue(this.read(project).own().listed(), "a module without a Dockerfile has nothing to list");
        Files.writeString(this.directory.resolve("Dockerfile"), FROM + BASE + '\n');
        Files.writeString(this.directory.resolve("web/Dockerfile"), FROM + BASE + '\n');
        ImageReportInputs never = this.read(project);
        Path own = Files.createDirectories(this.directory.resolve("target").resolve(ImageSource.MODULE_RESULTS));
        Path web = this.directory.resolve("target/airness/node/projects/web");
        Files.writeString(own.resolve(ImageEvidence.RESULT), "{\"status\": \"failed\", \"evidence\": []}");
        Files.writeString(web.resolve(ImageEvidence.RESULT), "{\"status\": \"passed\", \"evidence\": []}");
        ImageReportInputs failed = this.read(project);
        assertAll(
            () -> assertFalse(never.own().listed()),
            () -> assertEquals(Set.of(this.directory.resolve("web")), never.language().unlisted()),
            () -> assertFalse(failed.own().listed(), "a listing that failed leaves images unread"),
            () -> assertEquals(Set.of(), failed.language().unlisted())
        );
    }

    private ImageReportInputs read(MavenProject project) {
        try (OsvStub osv = new OsvStub()) {
            return ImageReportInputs.read(
                project, new ImageLookups(
                    osv.scan(), new ListedImages(Map.of(), Map.of()).images(), _ -> Optional.empty(), TODAY, LOG
                )
            );
        }
    }

    private MavenProject module(JsonNode sbom) {
        return this.module(sbom, FROM + BASE + " AS runtime\nCMD [\"node\"]\n");
    }

    private MavenProject module(JsonNode sbom, String dockerfile) {
        return ImageFixture.module(this.directory, sbom, dockerfile);
    }

    private static void assertListsEveryPackage(ImageReportInputs images) {
        assertEquals(2, images.packages().size());
        assertEquals(List.of(new SoftwareImage("web/Dockerfile", TAG)), images.shipped());
    }
}
