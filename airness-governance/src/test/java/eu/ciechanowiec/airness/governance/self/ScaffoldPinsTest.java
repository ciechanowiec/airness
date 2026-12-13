package eu.ciechanowiec.airness.governance.self;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
 * repository, so they can neither read the node harness's manifest nor call this repository's actions, and carry
 * their own copies of the pins those hold. Each copy equals the source the self workflows read, so a Playwright or
 * dev container tool bump can't leave a consumer pulling a stale image or starting the dev container with another
 * tool than this repository's CI.
 */
class ScaffoldPinsTest {

    private static final Path SCAFFOLD = Path.of(
        "airness-assets/src/main/resources/airness/files/node/.github%2Fworkflows%2Fverify-full.yml.asset"
    );
    private static final Pattern SPLIT_IMAGE = Pattern.compile(
        "image='([^']+@sha256:)'\\s+image=\"\\$\\{image}([a-f0-9]{64})\""
    );
    private static final Pattern BROWSER_IMAGE = Pattern.compile("\"browserImage\": \"([^\"]+)\"");
    private static final Pattern DEVCONTAINER_CLI = Pattern.compile("@devcontainers/cli@(\\S+)");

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
    void startsTheDevelopmentContainerWithTheToolOfTheSelfWorkflows() {
        Matcher action = DEVCONTAINER_CLI.matcher(
            SelfFiles.read(Path.of(".github", "actions", "start-devcontainer", "action.yml"))
        );
        String pinned = action.find() ? action.group(1) : "no dev container tool in the start-devcontainer action";
        List<Path> workflows = consumerWorkflows();
        assertTrue(workflows.size() > 1, "the scaffold and the workflows of the starters are found");
        for (Path workflow : workflows) {
            Matcher consumer = DEVCONTAINER_CLI.matcher(Files.readString(workflow));
            assertEquals(
                pinned, consumer.find() ? consumer.group(1) : "no dev container tool",
                workflow + " starts the dev container with the tool the self workflows start it with"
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
