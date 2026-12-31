package eu.ciechanowiec.airness.maven.image;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.maven.report.evidence.ImageDocuments;
import eu.ciechanowiec.airness.maven.report.evidence.OsvAdvisory;
import eu.ciechanowiec.airness.maven.report.evidence.OsvQuery;
import eu.ciechanowiec.airness.maven.report.evidence.ReportJson;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * A severe finding of the base whose fix no release ships is accepted for 30 days after the vulnerability became
 * public. Any other finding of the base waits without a limit.
 */
class OverdueJudgementTest {

    private static final String MODULE = "com.example:shop:pom:1";
    private static final String BASE = "node:26.8.2-alpine@sha256:" + "a".repeat(64);
    private static final String NEWER = "node:26.13.1-alpine@sha256:" + "c".repeat(64);
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 15);
    private static final String ZLIB_PACKAGE = "zlib";
    private static final String WAITING = "CVE-2026-7000";
    private static final String CRITICAL = "\"database_specific\": {\"severity\": \"CRITICAL\"}, ";
    private static final ImageInventory IMAGE = ImageInventory.of(
        ImageDocuments.document(
            "alpine", "3.24.1", ImageDocuments.apk(ZLIB_PACKAGE, ZLIB_PACKAGE, "1.3.2-r0")
        )
    );

    @Test
    void failsASevereBaseFindingWhoseFixNoReleaseShippedInTimeAndNamesTheWaysOut() {
        OsvAdvisory last = published("2026-10-16", CRITICAL);
        OsvAdvisory late = published("2026-10-15", CRITICAL);
        List<OsvAdvisory> severe = List.of(
            late, published("2026-10-15", "\"database_specific\": {\"severity\": \"HIGH\"}, "),
            published("2026-10-15", ""), rated(true, CRITICAL)
        );
        ImageVerdict verdict = judged(List.of(late), List.of());
        assertAll(
            () -> severe.forEach(
                finding -> assertEquals(
                    List.of(finding), judged(List.of(finding), List.of()).overdue(),
                    "critical, high, unrated and undated findings have a limit"
                )
            ),
            () -> assertEquals(List.of(), verdict.system(), "an overdue finding is reported once"),
            () -> assertEquals(
                List.of(
                    MODULE + " Dockerfile: zlib 1.3.2-r0 comes with the base image " + BASE + ", and no release of it"
                        + " ships the fix Alpine has published for CVE-2026-7000, public for more than 30 days; build"
                        + " FROM another base image that ships the fix or doesn't hold the package, remove the package"
                        + " from the final stage if the image does not use it, or record why it cannot be exploited in"
                        + " the module's Dependency-Check suppression document, in an entry with an until date at most"
                        + " 90 days ahead that names the packageUrl pkg:apk/alpine/zlib@1.3.2-r0."
                ),
                verdict.repairs().stream().map(ImageRepair::text).toList()
            ),
            () -> assertAwaits(last, "the thirtieth day is still in time")
        );
    }

    @Test
    void waitsWithoutALimitForWhatIsNotSevereOrHasNoFixAndPrefersAReleaseThatAnswers() {
        OsvAdvisory late = published("2020-01-01", CRITICAL);
        ImageVerdict answered = judged(
            List.of(late), List.of(ImageCandidate.of(NEWER, IMAGE, List.of()))
        );
        assertAll(
            () -> assertAwaits(
                published("2020-01-01", "\"database_specific\": {\"severity\": \"MODERATE\"}, "),
                "a medium finding has no limit"
            ),
            () -> assertAwaits(
                rated(false, CRITICAL + "\"published\": \"2020-01-01T00:00:00Z\", "),
                "no image can ship a fix its distribution never published"
            ),
            () -> assertEquals(List.of(), answered.overdue(), "an exception never hides a release that ships the fix"),
            () -> assertTrue(answered.system().getFirst().open()),
            () -> assertTrue(answered.repairs().getFirst().text().contains("with FROM " + NEWER))
        );
    }

    @Test
    void saysThatASevereFindingFailsWithoutAReleaseOnceItsFixIsPublished() {
        String plan = judged(
            List.of(rated(false, CRITICAL)), List.of()
        ).system().getFirst().mitigation().orElseThrow().plan();
        assertTrue(plan.contains("Once the fixed version is published, it also fails at once"), plan);
    }

    private static void assertAwaits(OsvAdvisory finding, String reason) {
        ImageVerdict verdict = judged(List.of(finding), List.of());
        assertAll(
            () -> assertEquals(List.of(), verdict.overdue(), reason),
            () -> assertTrue(verdict.system().getFirst().awaitingFix(), reason)
        );
    }

    private static OsvAdvisory published(String day, String rating) {
        return rated(
            true, rating + "\"published\": \"" + day + "T10:00:00Z\", "
        );
    }

    private static ImageVerdict judged(List<OsvAdvisory> findings, List<ImageCandidate> candidates) {
        ImageEvidence evidence = new ImageEvidence(
            "Dockerfile", Path.of("Dockerfile"), ImageDocuments.document("alpine", "3.24.1")
        );
        return new ImageJudgement(MODULE, evidence, IMAGE, Optional.of(BASE), Optional.of(IMAGE), TODAY)
            .judge(findings, candidates);
    }

    private static OsvAdvisory rated(boolean fixed, String fields) {
        ImagePackage held = IMAGE.packages().getFirst();
        String event = fixed ? ", {\"fixed\": \"99-r0\"}" : "";
        return OsvAdvisory.of(
            ReportJson.parse(
                """
                    {%s "id": "%s", "summary": "A defect",
                     "affected": [{"package": {"ecosystem": "Alpine:v3.24", "name": "zlib"},
                     "ranges": [{"type": "ECOSYSTEM", "events": [{"introduced": "0"}%s]}]}]}
                    """.formatted(fields, WAITING, event)
            ), OsvQuery.system(held.purl(), "Alpine:v3.24", held.source(), held.sourceVersion()), MODULE
        );
    }
}
