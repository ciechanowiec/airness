package eu.ciechanowiec.airness.it;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

// Each contract script of airness-node runs its contract in every pinned browser engine, through the pinned browser
// server the e2e gate starts, and fails when an engine breaks it.
@Tag("browser")
@ResourceLock("browser")
class BrowserEnginesTest {

    @Test
    void engineWebglPassesInEveryPinnedEngine() {
        Execution run = contract("engine-webgl");
        assertEquals(0, run.status(), run::toString);
    }

    @Test
    void settleFontsPassesInEveryPinnedEngine() {
        Execution run = contract("settle-fonts");
        assertEquals(0, run.status(), run::toString);
    }

    @Test
    void serverLifecyclePassesInEveryPinnedEngine() {
        Execution run = contract("server-lifecycle");
        assertEquals(0, run.status(), run::toString);
    }

    private static Execution contract(String name) {
        return Execution.run(
            "browser-" + name, Harness.repository().resolve("airness-node"), Map.of(),
            List.of(Harness.onPath("node").toString(), "scripts/browser/" + name + ".ts")
        );
    }
}
