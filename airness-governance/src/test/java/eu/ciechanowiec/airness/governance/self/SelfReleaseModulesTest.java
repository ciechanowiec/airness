package eu.ciechanowiec.airness.governance.self;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * The consumer suite is a module of the reactor that is published nowhere, so it packs no sources and no Javadoc. The
 * release workflow alone builds with the release profile, so a command there that reads the suite fails only once a
 * release is under way. Each of them therefore leaves the suite out, and so does the Central publishing plugin.
 */
class SelfReleaseModulesTest {

    private static final Pattern CONTINUATION = Pattern.compile("\\\\\\n\\s*");
    private static final Pattern PUBLICATION = Pattern.compile("\\bmvn .*(?:-Prelease|:publication-)");
    private static final Pattern WITHOUT_SUITE = Pattern.compile("-pl ['\"]!airness-it['\"]");

    @Test
    void leavesTheConsumerSuiteOutOfEveryPublicationCommand() {
        String workflow = SelfFiles.read(Path.of(".github/workflows/release.yml"));
        List<String> commands = CONTINUATION.matcher(workflow).replaceAll("").lines()
            .filter(line -> PUBLICATION.matcher(line).find())
            .map(String::strip)
            .toList();
        assertFalse(commands.isEmpty(), "the publication commands of the release workflow are found");
        assertEquals(
            List.of(),
            commands.stream().filter(command -> !WITHOUT_SUITE.matcher(command).find()).toList(),
            "each publication command of the release workflow leaves airness-it out"
        );
    }

    @Test
    void excludesTheConsumerSuiteFromMavenCentral() {
        assertTrue(
            SelfFiles.read(Path.of("pom.xml")).contains("<excludeArtifact>airness-it</excludeArtifact>"),
            "the Central publishing plugin excludes airness-it"
        );
    }
}
