package eu.ciechanowiec.airness.governance.commit;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/**
 * The statistics of a commit's diff are read from what git prints, binary and malformed lines included.
 */
class DiffStatsTest {

    @Test
    void parsesTextBinaryAndMalformedDiffStatistics() {
        DiffStat parsed = DiffStats.parse("2\t3\ta.txt\n-\t-\timage.png\ninvalid\n\t4\tempty.txt\n");
        assertEquals(new DiffStat(3, 9), parsed);
        assertEquals(new DiffStat(0, 0), DiffStats.parse("\n"));
    }
}
