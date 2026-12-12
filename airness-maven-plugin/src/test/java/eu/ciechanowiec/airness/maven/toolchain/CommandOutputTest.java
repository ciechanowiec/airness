package eu.ciechanowiec.airness.maven.toolchain;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * A command gives what it printed when it ends with success in time, and nothing otherwise.
 */
class CommandOutputTest {

    private static final Duration LIMIT = Duration.ofSeconds(10);

    @Test
    void givesWhatACommandPrintedWithoutTheWhitespaceAroundIt() {
        assertEquals(ToolAnswer.named("v1.2.3"), CommandOutput.of(List.of("sh", "-c", "echo ' v1.2.3 '"), LIMIT));
    }

    @Test
    void givesWhyACommandThatFailsCannotStartOrOutlastsItsLimitNamedNoRelease() {
        ToolAnswer failed = CommandOutput.of(List.of("sh", "-c", "echo 1.2.3; echo refused >&2; exit 3"), LIMIT);
        ToolAnswer absent = CommandOutput.of(List.of("airness-no-such-command"), LIMIT);
        ToolAnswer slow = CommandOutput.of(List.of("sh", "-c", "sleep 5"), Duration.ofSeconds(2));
        assertAll(
            () -> assertEquals(ToolAnswer.silent("refused"), failed),
            () -> assertTrue(absent.reason().contains("airness-no-such-command"), absent.reason()),
            () -> assertEquals(ToolAnswer.silent("it did not answer within 2 seconds"), slow)
        );
    }

    @Test
    void stopsACommandWhenTheBuildIsInterruptedAndKeepsTheInterrupt() {
        Thread.currentThread().interrupt();
        ToolAnswer interrupted = CommandOutput.of(List.of("sh", "-c", "sleep 5"), LIMIT);
        boolean kept = Thread.interrupted();
        assertAll(
            () -> assertEquals(
                ToolAnswer.silent("Interrupted while waiting for a tool to name its release"), interrupted
            ),
            () -> assertTrue(kept)
        );
    }
}
