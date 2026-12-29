package eu.ciechanowiec.airness.maven.node.project;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A workspace file holds pnpm to a strict floor of a day that excludes only harness packages.
 */
class ReleaseAgeFloorTest {

    private static final String LENIENT = "pnpm-workspace.yaml minimumReleaseAgeStrict: must be true; without it pnpm"
        + " installs a release younger than the floor and writes an exclusion for it rather than refusing";
    private static final String SHORT = "pnpm-workspace.yaml minimumReleaseAge: must be at least 1440 (a day, in"
        + " minutes), so pnpm refuses a release younger than that";

    @TempDir
    private Path directory;

    @SneakyThrows
    private List<String> problems(String workspace) {
        Files.writeString(this.directory.resolve("pnpm-workspace.yaml"), workspace);
        return ReleaseAgeFloor.problems(this.directory);
    }

    @Test
    void passesAStrictFloorOfADayThatExcludesOnlyTheHarness() {
        assertEquals(
            List.of(), this.problems(
                """
                    minimumReleaseAge: 1440
                    minimumReleaseAgeStrict: true
                    minimumReleaseAgeExclude:
                      - "@airness/node"
                      - "@airness/node@1.4.0"
                    """
            )
        );
    }

    @Test
    void failsAShortFloorALenientOneAndAnExclusionOfAnythingElse() {
        assertEquals(
            List.of(
                SHORT, LENIENT, exclusion("left-pad"), exclusion("@corp/kit@1.0.0"), exclusion("@airness/*")
            ), this.problems(
                """
                    minimumReleaseAge: 1439
                    minimumReleaseAgeStrict: false
                    minimumReleaseAgeExclude: [left-pad, "@corp/kit@1.0.0", "@airness/*"]
                    """
            )
        );
    }

    @Test
    void failsAProjectThatStatesNoFloorOrStatesItAsText() {
        assertEquals(List.of(SHORT, LENIENT), ReleaseAgeFloor.problems(this.directory), "no workspace file");
        assertEquals(List.of(SHORT, LENIENT), this.problems("packages: [web]\n"));
        assertEquals(
            List.of(SHORT, LENIENT),
            this.problems("minimumReleaseAge: \"1440\"\nminimumReleaseAgeStrict: \"true\"\n")
        );
    }

    private static String exclusion(String entry) {
        return "pnpm-workspace.yaml minimumReleaseAgeExclude: names " + entry + "; only a harness package may be"
            + " excluded from the floor, so wait for the release to age instead";
    }
}
