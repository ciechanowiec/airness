package eu.ciechanowiec.airness.governance.action;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.GitFixture;
import eu.ciechanowiec.airness.governance.SelfModules;
import eu.ciechanowiec.airness.governance.Verdicts;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * A pin is the commit of the release its comment names, and fails once a newer release has been out too long.
 */
class ActionFreshnessCheckTest {

    private static final String WORKFLOW = ".github/workflows/ci.yml";
    private static final String FIRST = "1".repeat(40);
    private static final String SECOND = "2".repeat(40);
    private static final String THIRD = "3".repeat(40);
    private static final String UNKNOWN = "9".repeat(40);
    private static final String ACTION = "octo/cache@";
    private static final String NEWEST = " # v6.1.0";
    private static final String OLDER = " # v6.0.0";
    private static final String PLACE = WORKFLOW + ":5: ";
    private static final String MOVABLE
        = " - a tag or a branch, which can be moved to another commit at any time; use ";
    private static final Map<String, Released> CACHE = Map.of(
        "v5.0.0", new Released(FIRST, "2026-01-01T00:00:00Z"),
        "v6.0.0", new Released(SECOND, "2026-06-01T00:00:00Z"),
        "v6", new Released(THIRD, "2026-06-20T00:00:00Z"),
        "v6.1.0", new Released(THIRD, "2026-06-20T00:00:00Z")
    );

    private static ActionFreshnessCheck check(String now, String... uses) {
        return check(now, CACHE, ActionRuntimes.steps(uses));
    }

    private static ActionFreshnessCheck check(String now, Map<String, Released> releases, String yaml) {
        Path root = new GitFixture("freshness").write(WORKFLOW, yaml).root();
        return new ActionFreshnessCheck(
            root, List.of(root.resolve(WORKFLOW)), new Recorded(Map.of("octo/cache", releases)),
            new ActionBound(Instant.parse(now), ActionFreshnessCheck.DAYS)
        );
    }

    private static List<String> unstated(ActionFreshnessCheck check) {
        return Verdicts.offences(check.findings(), "not pinned to the commit");
    }

    private static List<String> overdue(ActionFreshnessCheck check) {
        return Verdicts.offences(check.findings(), "for more than 30 days");
    }

    @Test
    void passesTheNewestRelease() {
        ActionFreshnessCheck check = check("2027-06-01T00:00:00Z", ACTION + THIRD + NEWEST);
        assertAll(
            () -> assertEquals(List.of(), unstated(check)),
            () -> assertEquals(List.of(), overdue(check)),
            () -> assertEquals(List.of(), check.updates()),
            () -> assertEquals(List.of(), check.unjudged()),
            () -> assertEquals(1, check.scanned())
        );
    }

    @Test
    void warnsOfANewerReleaseUntilTheBoundFailsThePin() {
        String pin = "octo/cache/restore@" + SECOND + OLDER;
        ActionFreshnessCheck within = check("2026-07-20T00:00:00Z", pin);
        ActionFreshnessCheck beyond = check("2026-07-20T00:00:01Z", pin);
        assertAll(
            () -> assertEquals(List.of(), overdue(within), "thirty days are allowed"),
            () -> assertEquals(
                List.of(
                    "octo/cache v6.0.0 -> octo/cache/restore@" + THIRD + " # v6.1.0, fails after 2026-07-20"
                ), within.updates()
            ),
            () -> assertEquals(
                List.of(
                    PLACE + pin + " - v6.1.0 has been out since 2026-06-20, more than 30 days; use octo/cache/restore@"
                        + THIRD + NEWEST
                ), overdue(beyond)
            ),
            () -> assertEquals(List.of(), beyond.updates(), "a finding is not repeated as a warning")
        );
    }

    @Test
    void countsFromTheFirstNewerReleaseAndAsksForTheNewestSettledOne() {
        String pin = ACTION + FIRST + " # v5.0.0";
        ActionFreshnessCheck released = check("2026-07-02T00:00:00Z", pin);
        Map<String, Released> fresh = Map.of(
            "v5.0.0", new Released(FIRST, "2026-01-01T00:00:00Z"),
            "v6.0.0", new Released(SECOND, "2026-06-01T00:00:00Z"),
            "v6.1.0", new Released(THIRD, "2026-07-01T12:00:00Z")
        );
        ActionFreshnessCheck unsettled = check("2026-07-02T00:00:00Z", fresh, ActionRuntimes.steps(pin));
        assertAll(
            () -> assertEquals(
                List.of(
                    PLACE + pin + " - v6.0.0 has been out since 2026-06-01, more than 30 days; use octo/cache@" + THIRD
                        + NEWEST
                ), overdue(released)
            ),
            () -> assertTrue(
                overdue(unsettled).getFirst().endsWith("; use octo/cache@" + SECOND + OLDER),
                "a release younger than a day is not asked for"
            )
        );
    }

    @Test
    void saysNothingOfAReleaseYoungerThanADay() {
        ActionFreshnessCheck check = check("2026-06-20T23:59:59Z", ACTION + SECOND + OLDER);
        assertAll(
            () -> assertEquals(List.of(), overdue(check)),
            () -> assertEquals(List.of(), check.updates())
        );
    }

    @Test
    void ignoresALaterRepairOfAnOlderVersion() {
        Map<String, Released> releases = Map.of(
            "v5.1.0", new Released(FIRST, "2026-06-20T00:00:00Z"),
            "v6.0.0", new Released(SECOND, "2026-01-01T00:00:00Z")
        );
        ActionFreshnessCheck check = check(
            "2026-12-01T00:00:00Z", releases, ActionRuntimes.steps(ACTION + SECOND + OLDER)
        );
        assertAll(
            () -> assertEquals(List.of(), overdue(check)),
            () -> assertEquals(List.of(), check.updates())
        );
    }

    @Test
    void refusesATagOrABranchEvenWhereItNamesARelease() {
        assertEquals(
            List.of(
                PLACE + "octo/cache@v6" + MOVABLE + ACTION + THIRD + NEWEST,
                WORKFLOW + ":6: octo/cache@v6.1.0" + MOVABLE + ACTION + THIRD + NEWEST,
                WORKFLOW + ":7: octo/cache@main" + MOVABLE + ACTION + THIRD + NEWEST
            ),
            unstated(check("2026-07-01T00:00:00Z", "octo/cache@v6", "octo/cache@v6.1.0 # v6.1.0", "octo/cache@main"))
        );
    }

    @Test
    void refusesACommitWhoseCommentNamesNoRelease() {
        String pinned = ACTION + SECOND;
        String wrong = "its comment names no stable release of octo/cache; use " + pinned + OLDER;
        assertEquals(
            List.of(
                PLACE + pinned + " - no comment names its release; use " + pinned + OLDER,
                WORKFLOW + ":6: " + pinned + " # v6 - " + wrong,
                WORKFLOW + ":7: " + pinned + " # 6.0.0 - " + wrong,
                WORKFLOW + ":8: octo/cache@" + UNKNOWN + " - no comment names its release; use octo/cache@" + THIRD
                    + NEWEST
            ),
            unstated(
                check(
                    "2026-07-01T00:00:00Z", pinned, pinned + " # v6", pinned + " # 6.0.0", ACTION + UNKNOWN
                )
            )
        );
    }

    @Test
    void refusesACommitThatIsNotTheOneOfTheReleaseItNames() {
        ActionFreshnessCheck check = check(
            "2026-12-01T00:00:00Z", ACTION + FIRST + NEWEST, ACTION + UNKNOWN + " # v5.0.0"
        );
        assertAll(
            () -> assertEquals(
                List.of(
                    PLACE + ACTION + FIRST + " # v6.1.0 - v6.1.0 is the commit " + THIRD + "; use octo/cache@"
                        + FIRST + " # v5.0.0",
                    WORKFLOW + ":6: octo/cache@" + UNKNOWN + " # v5.0.0 - v5.0.0 is the commit " + FIRST
                        + "; use the pinned commit until a person has compared the two, because the publisher may have"
                        + " moved the tag"
                ), unstated(check)
            ),
            () -> assertEquals(List.of(), overdue(check), "one pin is reported once")
        );
    }

    @Test
    void readsThePinHoweverItIsWritten() {
        String yaml = """
            jobs:
              build:
                steps:
                  - uses: '%1$s' # v6.0.0
                  - uses: "%1$s"    #v6.0.0
                  - uses: %1$s # v6.0.0 keeps the cache
                  - { uses: %1$s, with: { path: '#' } } # v6.0.0
                  - name: cache
                    uses: %1$s\t# v6.0.0
            """.formatted(ACTION + SECOND);
        ActionFreshnessCheck check = check("2026-12-01T00:00:00Z", CACHE, yaml);
        assertAll(
            () -> assertEquals(List.of(), unstated(check)),
            () -> assertEquals(
                List.of("4", "5", "6", "7", "9"), overdue(check).stream().map(line -> line.split(":", 3)[1]).toList()
            )
        );
    }

    @Test
    void holdsAirnessItselfToAShorterBoundThanAGovernedRepository() {
        Map<String, Released> releases = Map.of(
            "v6.0.0", new Released(SECOND, "2026-06-01T00:00:00Z"),
            "v6.1.0", new Released(THIRD, Instant.now().minus(Duration.ofDays(20)).toString())
        );
        Path root = new GitFixture("freshness-self")
            .write(WORKFLOW, ActionRuntimes.steps(ACTION + SECOND + OLDER))
            .root();
        Recorded source = new Recorded(Map.of("octo/cache", releases));
        ActionFreshnessCheck governed = ActionFreshnessCheck.governed(root, source);
        assertAll(
            () -> assertEquals(
                1, Verdicts.offences(ActionFreshnessCheck.self(root, source).findings(), "more than 14 days").size()
            ),
            () -> assertEquals(List.of(), overdue(governed)),
            () -> assertEquals(1, governed.updates().size())
        );
    }

    @Test
    void readsTheCommentOnTheLineOfTheValue() {
        String yaml = "jobs:\r  build:\r\n    steps:\n      - uses:\n          " + ACTION + THIRD + NEWEST + "\n";
        assertEquals(List.of(), unstated(check("2026-07-01T00:00:00Z", CACHE, yaml)));
    }

    @Test
    void passesOverWhatNamesNoActionInAnotherRepository() {
        ActionFreshnessCheck check = check(
            "2026-07-01T00:00:00Z", "./.github/actions/own", "docker://alpine:3", "octo/ci/.github/workflows/a.yml@v1",
            "octo/${{ matrix.action }}@v1"
        );
        assertAll(
            () -> assertEquals(List.of(), unstated(check)),
            () -> assertEquals(List.of(), check.unjudged())
        );
    }

    @Test
    void reportsAnActionItCannotJudgeAndStillAsksForACommit() {
        ActionFreshnessCheck check = check("2026-07-01T00:00:00Z", "octo/hidden@v1", "octo/hidden@" + FIRST);
        ActionFreshnessCheck untagged = check(
            "2026-07-01T00:00:00Z", Map.of("nightly", new Released(FIRST, "2026-01-01T00:00:00Z")),
            ActionRuntimes.steps(ACTION + FIRST)
        );
        assertAll(
            () -> assertEquals(
                List.of(PLACE + "octo/hidden@v1" + MOVABLE + "the full commit it points to"), unstated(check)
            ),
            () -> assertEquals(List.of("octo/hidden is shown to no anonymous reader"), check.unjudged()),
            () -> assertEquals(List.of("octo/cache tags no version"), untagged.unjudged()),
            () -> assertEquals(List.of(), unstated(untagged))
        );
    }

    @Test
    void readsTheWorkflowsAndCompositeActionsOfAGovernedRepository() {
        Path root = new GitFixture("freshness-files")
            .write(WORKFLOW, ActionRuntimes.steps("octo/cache@v6"))
            .write(".github/actions/own/action.yml", ActionRuntimes.composite("octo/cache@v6"))
            .write("starter/.github/workflows/ci.yml", ActionRuntimes.steps("octo/cache@v6"))
            .root();
        Recorded source = new Recorded(Map.of("octo/cache", CACHE));
        assertAll(
            () -> assertEquals(2, unstated(ActionFreshnessCheck.governed(root, source)).size()),
            () -> assertEquals(3, unstated(ActionFreshnessCheck.self(root, source)).size())
        );
    }

    @Test
    void holdsTheWorkflowsAirnessHandsToProjects() {
        Path root = SelfModules.repository();
        List<String> files = ActionFreshnessCheck.selfFiles(root).stream()
            .map(file -> root.relativize(file).toString())
            .toList();
        assertTrue(
            files.containsAll(
                List.of(
                    ".github/workflows/verify-self.yml", "airness-starters/spring-boot/.github/workflows/release.yml",
                    "airness-assets/src/main/resources/airness/files/node/.github%2Fworkflows%2Fverify-full.yml.asset"
                )
            ), files::toString
        );
    }

    /**
     * One tag as a test states it.
     *
     * @param commit the commit it points to
     * @param date   when it came out
     */
    private record Released(String commit, String date) {
    }

    /**
     * A source that answers from a map, by repository and tag.
     *
     * @param repositories the tags of each repository
     */
    private record Recorded(Map<String, Map<String, Released>> repositories) implements ActionReleaseSource {

        @Override
        public Optional<ActionReleases> releases(String slug) {
            return Optional.ofNullable(this.repositories.get(slug)).map(
                tags -> ActionReleases.of(
                    tags.entrySet().stream()
                        .collect(Collectors.toMap(Map.Entry::getKey, tag -> tag.getValue().commit()))
                )
            );
        }

        @Override
        public Instant date(String slug, ActionRelease release) {
            return Optional.ofNullable(this.repositories.get(slug))
                .flatMap(tags -> Optional.ofNullable(tags.get(release.tag())))
                .map(tag -> Instant.parse(tag.date()))
                .orElseThrow(() -> new IllegalStateException("No date recorded for " + slug + ' ' + release.tag()));
        }
    }
}
