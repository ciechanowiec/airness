package eu.ciechanowiec.airness.governance.self;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.SelfModules;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;

/**
 * The full-verification workflow scaffold and the workflows of the starter applications run in a consumer
 * repository, so they can neither read the node harness's manifest nor call this repository's actions. The browser
 * image they pull is a copy that equals the one the node harness pins, so a Playwright bump can't leave a consumer
 * pulling a stale image. The dev container they start through the managed script every governed repository carries,
 * as this repository's own workflows do, so no workflow holds a copy of the start that an Airness upgrade leaves
 * stale.
 */
class ScaffoldPinsTest {

    private static final Path SCAFFOLD = Path.of(
        "airness-assets/src/main/resources/airness/files/node/.github%2Fworkflows%2Fverify-full.yml.asset"
    );
    private static final Pattern SPLIT_IMAGE = Pattern.compile(
        "image='([^']+@sha256:)'\\s+image=\"\\$\\{image}([a-f0-9]{64})\""
    );
    private static final Pattern BROWSER_IMAGE = Pattern.compile("\"browserImage\": \"([^\"]+)\"");
    private static final Pattern DEVCONTAINER_CLI = Pattern.compile("@devcontainers/cli@");
    private static final String START = "sh .devcontainer/ci-start.sh";

    @Test
    void pullsTheBrowserImageTheNodeHarnessPins() {
        Matcher scaffold = SPLIT_IMAGE.matcher(SelfFiles.read(SCAFFOLD));
        Matcher manifest = BROWSER_IMAGE.matcher(SelfFiles.read(Path.of("airness-node", "package.json")));
        assertEquals(
            manifest.find() ? List.of(manifest.group(1)) : List.of("no browserImage in airness-node"),
            scaffold.find() ? List.of(scaffold.group(1) + scaffold.group(2)) : List.of("no image in the scaffold"),
            "the scaffold pre-pulls the image the e2e gate connects to"
        );
    }

    @Test
    @SneakyThrows
    void startsTheDevelopmentContainerThroughTheManagedScript() {
        List<Path> workflows = Stream.concat(
            Stream.of(SelfModules.repository().resolve(".github/actions/start-devcontainer/action.yml")),
            consumerWorkflows().stream()
        ).toList();
        assertTrue(workflows.size() > 2, "the action, the scaffold and the workflows of the starters are found");
        for (Path workflow : workflows) {
            String text = Files.readString(workflow);
            assertTrue(text.contains(START), workflow + " starts the dev container with " + START);
            assertFalse(
                DEVCONTAINER_CLI.matcher(text).find(),
                workflow + " installs no dev container tool of its own, which " + START + " installs"
            );
        }
    }

    // The scaffold and every workflow of every starter, found rather than named, so a new starter is held too.
    private static List<Path> consumerWorkflows() {
        Path root = SelfModules.repository();
        return Stream.concat(
            Stream.of(root.resolve(SCAFFOLD)),
            listed(root.resolve("airness-starters")).stream()
                .map(starter -> starter.resolve(".github").resolve("workflows"))
                .filter(Files::isDirectory)
                .flatMap(directory -> listed(directory).stream())
        ).toList();
    }

    @SneakyThrows
    private static List<Path> listed(Path directory) {
        try (Stream<Path> entries = Files.list(directory)) {
            return entries.sorted().toList();
        }
    }
}
