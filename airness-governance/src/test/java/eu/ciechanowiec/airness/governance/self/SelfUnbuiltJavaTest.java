package eu.ciechanowiec.airness.governance.self;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.governance.SelfModules;
import eu.ciechanowiec.airness.governance.java.UnbuiltJavaCheck;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class SelfUnbuiltJavaTest {

    // Java this repository keeps as data rather than as its own code: the consumer fixtures the integration suite
    // copies into the projects it builds, and the starters airness:new makes an application from, each of which
    // that suite builds under Extended verification.
    private static final List<String> DATA = List.of("airness-it/fixtures", "airness-starters");

    @Test
    void keepsEverySourceWithinTheModulesItsSelfTestsRead() {
        Path repository = SelfModules.repository();
        List<Path> claimed = Stream.concat(
            SelfModules.withJava().stream().flatMap(module -> SelfModules.sourceRoots(module).stream()),
            DATA.stream().map(repository::resolve)
        ).toList();
        assertEquals(
            List.of(),
            new UnbuiltJavaCheck(repository, claimed).findings().offences(),
            "a source no self-test reads passes every rule unread, as a module only a profile declares once did"
        );
    }
}
