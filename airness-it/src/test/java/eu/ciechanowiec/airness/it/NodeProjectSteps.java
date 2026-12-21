package eu.ciechanowiec.airness.it;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;

/**
 * Steps the node cases take on a consumer: copying the node-project fixture, declaring the node projects in the
 * consumer's project file, reading the Node and pnpm the toolchain pins, finding a postinstall marker and running a
 * Python step on a file of the project.
 */
@UtilityClass
public final class NodeProjectSteps {

    private static final String NODE_FIXTURE = "node-project";
    private static final String NODE_VERSION = "@NODE_VERSION@";
    private static final String MARKER = "postinstall-ran";
    private static final String PROJECTS = "@NODE_PROJECTS@";
    private static final String BUILD = "@BUILD@";

    private static final String POM = """
        <?xml version="1.0" encoding="UTF-8"?>
        <project xmlns="http://maven.apache.org/POM/4.0.0">
            <modelVersion>4.0.0</modelVersion>

            <parent>
                <groupId>eu.ciechanowiec</groupId>
                <artifactId>airness-parent-java</artifactId>
                <version>@AIRNESS_VERSION@</version>
            </parent>

            <groupId>org.sample</groupId>
            <artifactId>consumer</artifactId>
            <version>9.4.2</version>

            <properties>
                <airness.node.projects>@NODE_PROJECTS@</airness.node.projects>
                <airness.package.root>org.sample</airness.package.root>
            </properties>@BUILD@
        </project>
        """;

    /**
     * The release of a tool the toolchain manifest pins.
     *
     * @param tool the tool, such as {@code node} or {@code pnpm}
     * @return its version
     */
    @SneakyThrows
    public static String pinned(String tool) {
        String key = tool + ".version=";
        try (Stream<String> lines = Files.lines(Harness.repository().resolve(".airness/toolchain.properties"))) {
            return lines.filter(line -> line.startsWith(key)).map(line -> line.substring(key.length())).findFirst()
                .orElseThrow(() -> new IllegalStateException("the toolchain manifest pins no " + tool));
        }
    }

    /**
     * The release of a tool the toolchain manifest pins, as a pattern whose dots match dots alone.
     *
     * @param tool the tool, such as {@code node} or {@code pnpm}
     * @return the pattern
     */
    public static String pinnedPattern(String tool) {
        return pinned(tool).replace(".", "[.]");
    }

    /**
     * The search path with the directories of the toolchain's Node and pnpm ahead of the inherited one, as a fixture
     * that runs pnpm by path sets it.
     *
     * @return the search path
     */
    public static String toolchainPath() {
        String inherited = Optional.ofNullable(System.getenv("PATH")).orElse("");
        return Harness.onPath("node").getParent() + File.pathSeparator + Harness.onPath("pnpm").getParent()
            + File.pathSeparator + inherited;
    }

    /**
     * Copies the node-project fixture into the consumer, writing in the harness version and the Node version the
     * harness pins, which the spec of its member asserts.
     *
     * @param consumer the consumer
     * @param relative where the node project goes, relative to the consumer root
     * @return the consumer
     */
    public static Consumer copyNodeFixture(Consumer consumer, String relative) {
        consumer.copyFrom(Harness.fixture(NODE_FIXTURE), relative).version(relative + "/package.json");
        String node = pinned("node");
        return consumer.edit(relative + "/member/tests/total.spec.ts", spec -> spec.replace(NODE_VERSION, node));
    }

    /**
     * A node project of the consumer, seen as a project of its own, such as for installing its dependencies.
     *
     * @param consumer the consumer
     * @param relative the node project, relative to the consumer root
     * @return the node project
     */
    public static Consumer project(Consumer consumer, String relative) {
        return Consumer.empty(Harness.scratch().relativize(consumer.directory().resolve(relative)).toString());
    }

    /**
     * Rewrites the consumer's project file to declare its node projects, with any build plugins the case needs, and
     * gives it metadata of its own.
     *
     * @param consumer the consumer
     * @param projects the value of {@code airness.node.projects}
     * @param build    the text that follows the properties, empty when the case needs no build plugin
     * @return the consumer
     */
    public static Consumer declareNodeProjects(Consumer consumer, String projects, String build) {
        String pom = POM.replace(PROJECTS, projects).replace(BUILD, build);
        return consumer.write("pom.xml", PomEdits.ownMetadata(pom, "consumer"));
    }

    /**
     * Copies files and directories of a project, those of them that exist, into a directory of their own at the same
     * relative paths, for a file a later build of the project rewrites.
     *
     * @param source    the project
     * @param name      the name of the copy's directory, unique within the run
     * @param relatives the files and directories, relative to the project root
     * @return the copy
     */
    public static Consumer copyAside(Consumer source, String name, List<String> relatives) {
        Consumer copy = Consumer.empty(name);
        for (String relative : relatives) {
            Path original = source.directory().resolve(relative);
            if (Files.exists(original)) {
                copy.copyFrom(original, relative);
            }
        }
        return copy;
    }

    /**
     * Whether the postinstall marker of a fixture package exists in a virtual store.
     *
     * @param store the virtual store
     * @param name  a part of the path of the package
     * @return whether a marker exists
     */
    @SneakyThrows
    public static boolean postinstallRan(Path store, String name) {
        if (!Files.isDirectory(store)) {
            return false;
        }
        try (Stream<Path> paths = Files.walk(store)) {
            return paths.anyMatch(path -> path.endsWith(MARKER) && path.toString().contains(name));
        }
    }

    /**
     * Runs a Python step the case cannot go on without in the consumer, such as one that edits a file of it, and
     * fails the case with its log when the step fails.
     *
     * @param consumer the consumer
     * @param id       the name the execution's log is written under, unique within the run
     * @param program  the arguments of {@code python3}: a script file or {@code -c} and a script, then its arguments
     * @return the consumer
     */
    @SneakyThrows
    public static Consumer python(Consumer consumer, String id, List<String> program) {
        Execution.require(id, consumer.directory(), Stream.concat(Stream.of("python3"), program.stream()).toList());
        return consumer;
    }
}
