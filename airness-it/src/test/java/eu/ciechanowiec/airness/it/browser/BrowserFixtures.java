package eu.ciechanowiec.airness.it.browser;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.Harness;
import eu.ciechanowiec.airness.it.NpmRegistry;
import eu.ciechanowiec.airness.it.PomEdits;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;

/**
 * The real Next application the browser sweep cases build: each case makes a fixture of its own from
 * {@code airness-it/fixtures/node-next}, has a generator of {@code airness-node/scripts/browser} write the pages of
 * its scenario, commits them and sweeps them through the installed Maven and Node boundary. The pure rule variants
 * live in Vitest, so these cases prove discovery, measurement and wiring.
 */
@UtilityClass
final class BrowserFixtures {

    private static final String QUIET = "--quiet";
    private static final List<String> SWEEP = List.of(
        "-Pextended,delta", "airness:node-gate@node-gate-build", "airness:node-gate@node-gate-e2e"
    );

    private static final String POM = """
        <project xmlns="http://maven.apache.org/POM/4.0.0">
            <modelVersion>4.0.0</modelVersion>

            <parent>
                <groupId>eu.ciechanowiec</groupId>
                <artifactId>airness-parent-node</artifactId>
                <version>@AIRNESS_VERSION@</version>
            </parent>

            <groupId>org.sample</groupId>
            <artifactId>browser-contract</artifactId>
            <version>1.0.0</version>
            <packaging>pom</packaging>

            <properties>
                <airness.package.root>org.sample</airness.package.root>
            </properties>
        </project>
        """;

    private static final String BODY
        = "The real application proves browser discovery, measurement and the installed harness boundary.";

    /**
     * A fresh browser fixture: the Next application with its dependencies installed, the browser contract's
     * {@code pom.xml}, a Git repository of its own, the managed files synchronized and the valid accessibility page.
     * Nothing is committed yet.
     *
     * @param name the name of its directory, unique within the run, which also names its asset synchronization
     * @return the fixture
     */
    @SneakyThrows
    static Consumer prepared(String name) {
        Consumer fixture = Consumer.empty(name).copyFrom(Harness.fixture("node-next"), ".").version("package.json");
        NpmRegistry.shared().install(fixture);
        fixture.write("pom.xml", POM).edit("pom.xml", pom -> PomEdits.ownMetadata(pom, "browser-contract"))
            .git("init", QUIET, "--initial-branch=main").git("config", "user.name", "Fixture")
            .git("config", "user.email", "fixture@example.invalid")
            .prepare(name + "-assets", QUIET, "airness:assets-sync");
        return generated(fixture, "create-a11y-page", "valid");
    }

    /**
     * Has a generator of {@code airness-node/scripts/browser} write a scenario into the fixture, with the toolchain's
     * Node, which must succeed.
     *
     * @param fixture   the fixture, handed to the generator as its first argument
     * @param generator the generator's name, without {@code .ts}
     * @param arguments the generator's further arguments, such as the mode of the scenario
     * @return the fixture
     */
    @SneakyThrows
    static Consumer generated(Consumer fixture, String generator, String... arguments) {
        String script = "scripts/browser/" + generator + ".ts";
        List<String> command = Stream.concat(
            Stream.of(Harness.onPath("node").toString(), script, fixture.directory().toString()), Stream.of(arguments)
        ).toList();
        String name = fixture.directory().getFileName().toString();
        String id = Stream.concat(Stream.of(name, generator), Stream.of(arguments)).collect(Collectors.joining("_"));
        Execution.require(id, Harness.repository().resolve("airness-node"), command);
        return fixture;
    }

    /**
     * Commits everything the fixture holds as the record of a scenario.
     *
     * @param fixture  the fixture
     * @param scenario what the commit records
     * @return the fixture
     */
    static Consumer committed(Consumer fixture, String scenario) {
        return fixture.commit("test(browser): record the " + scenario + " scenario", BODY);
    }

    /**
     * Builds the fixture's pages and sweeps them in a browser with Extended verification scoped to the change.
     *
     * @param fixture the fixture
     * @param id      the name the execution's log is written under, unique within the run
     * @return the finished build
     */
    static Execution swept(Consumer fixture, String id) {
        return fixture.maven(id, SWEEP.toArray(String[]::new));
    }

    /**
     * Builds and sweeps the fixture's pages as {@link #swept(Consumer, String)} does, with variables the generated
     * pages and specifications read set beside the inherited ones.
     *
     * @param fixture     the fixture
     * @param id          the name the execution's log is written under, unique within the run
     * @param environment the variables
     * @return the finished build
     */
    static Execution swept(Consumer fixture, String id, Map<String, String> environment) {
        return fixture.maven(id, environment, SWEEP.toArray(String[]::new));
    }

    /**
     * Whether a sweep printed a line holding the text, taken literally, as {@code grep -F} finds it.
     *
     * @param run  the sweep
     * @param text the text
     * @return whether a line holds it
     */
    static boolean reports(Execution run, String text) {
        return run.lines().stream().anyMatch(line -> line.contains(text));
    }

    /**
     * Runs one contract script of airness-node, which checks its contract in every pinned browser engine through
     * the pinned browser server the e2e gate starts.
     *
     * @param name the script, without its directory and extension
     * @return the run
     */
    static Execution contract(String name) {
        return Execution.run(
            "browser-" + name, Harness.repository().resolve("airness-node"), Map.of(),
            List.of(Harness.onPath("node").toString(), "scripts/browser/" + name + ".ts")
        );
    }
}
