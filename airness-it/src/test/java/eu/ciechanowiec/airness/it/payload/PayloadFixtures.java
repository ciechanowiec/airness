package eu.ciechanowiec.airness.it.payload;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.Harness;
import eu.ciechanowiec.airness.it.NpmRegistry;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;

/**
 * The Payload stack against a real Payload application, from the artefacts {@code mvn install} put in the local
 * repository and the {@code @airness/payload} tarball the reactor packed, served beside {@code @airness/node} by a
 * registry of its own. The conforming application must pass every gate. The same application with one defect planted
 * per Payload gate must report each one in a single report-only build, and fail an enforcing build. The rule variants
 * are proven by the Vitest suite of airness-payload-node, and this proves each gate is bound in the installed parent
 * and reaches its finding through {@code airness:node-gate}.
 *
 * <p>The defects are planted in the conforming application itself, once the browser check has copied it, so every
 * build runs once and in that order, each when the first case reaches it.
 */
@UtilityClass
final class PayloadFixtures {

    /**
     * The minutes a case of the Payload application may take: the first case to reach the defective application waits
     * for the preparation, the conforming build, the browser check and both defective builds.
     */
    static final long SETUP_MINUTES = 90;

    /**
     * A release of the package this reactor did not build: the same package at another version, which a fixture
     * resolving it must fail wiring for, since airness-parent-payload names this reactor's version.
     */
    static final String MISMATCHED_VERSION = "1.99.0";

    // The variables a Payload configuration validates when it is imported, inert placeholders nothing connects to.
    // The Payload CLI the site preparation runs and the browser check's application read them from the process.
    private static final Map<String, String> PLACEHOLDERS = Map.of(
        "PAYLOAD_SECRET", "airness-it-placeholder", "DATABASE_URL", "postgres://127.0.0.1:5432/airness-it"
    );
    private static final String MANIFEST = "package.json";
    private static final String FIXTURE_SUFFIX = ".fixture";

    /**
     * The placeholders of the variables a Payload configuration validates when it is imported.
     *
     * @return the variables, by name
     */
    static Map<String, String> placeholders() {
        return PLACEHOLDERS;
    }

    /**
     * The conforming application, once its build is over.
     *
     * @return the application
     */
    static Consumer site() {
        return Conforming.SITE;
    }

    /**
     * The build of the conforming application, which carries no placeholder: the Payload layer hands its analysis
     * placeholders to the gates that import the configuration, knip's Payload plugin among them, so a clean checkout
     * verifies without a workflow supplying them.
     *
     * @return the finished build
     */
    static Execution conforming() {
        return Conforming.BUILD;
    }

    /**
     * The ESLint configuration of the conforming application, as it was right after its build.
     *
     * @return its text, or nothing when it does not exist
     */
    static Optional<String> eslintConfiguration() {
        return Conforming.ESLINT;
    }

    /**
     * The agent settings of the conforming application, as they were right after its build.
     *
     * @return their text, or nothing when they do not exist
     */
    static Optional<String> agentSettings() {
        return Conforming.SETTINGS;
    }

    /**
     * The report-only build of the application with one defect planted per Payload gate.
     *
     * @return the finished build
     */
    static Execution report() {
        return Defective.REPORT;
    }

    /**
     * The enforcing build of the application with one defect planted per Payload gate.
     *
     * @return the finished build
     */
    static Execution enforced() {
        return Defective.ENFORCED;
    }

    /**
     * Runs a command a case cannot go on without, with variables set beside the inherited ones, and fails the case
     * with its log when it fails.
     *
     * @param project the directory it runs in
     * @param id      the name its log is written under, unique within the run
     * @param set     the variables set for it
     * @param command the command and its arguments
     * @throws IOException when the command fails
     */
    static void require(Consumer project, String id, Map<String, String> set, List<String> command) throws IOException {
        succeeded(project, Execution.run(id, project.directory(), set, command));
    }

    /**
     * Fails the case with an execution's log when the execution, a step the case cannot go on without, failed.
     *
     * @param project   the directory it ran in
     * @param execution the finished execution
     * @throws IOException when the execution failed
     */
    static void succeeded(Consumer project, Execution execution) throws IOException {
        if (execution.status() != 0) {
            throw new IOException(
                "setup " + execution.id() + " failed in " + project.directory() + System.lineSeparator() + execution
            );
        }
    }

    /**
     * A script under {@code airness-it/fixtures/payload/scripts}.
     *
     * @param name the script's file name
     * @return its absolute path
     */
    static String script(String name) {
        return Harness.fixture("payload/scripts").resolve(name).toString();
    }

    private static final class Packages {

        private static final NpmRegistry REGISTRY = NpmRegistry.serving(staged());

        // Stages the packed @airness/payload and its repack at the mismatched version. The repack is written entry by
        // entry with fixed owners, modes and times, so it is the same archive on every platform and every run.
        @SneakyThrows
        private static List<Path> staged() {
            Path staging = Files.createTempDirectory(Harness.scratch(), ".payload-packages-");
            Path packed = staging.resolve("airness-payload.tgz");
            Path mismatched = staging.resolve("airness-payload-" + MISMATCHED_VERSION + ".tgz");
            String tarball = "airness-payload-node/target/airness-payload-" + Harness.version() + ".tgz";
            Files.copy(Harness.repository().resolve(tarball), packed);
            Execution.require(
                "payload_repack", staging, List.of(
                    "python3", script("repack-package.py"), packed.toString(), mismatched.toString(), MISMATCHED_VERSION
                )
            );
            return List.of(packed, mismatched);
        }
    }

    private static final class Conforming {

        private static final String SETTINGS_FILE = ".claude/settings.json";
        private static final String STALE_SETTINGS = """
            {"permissions": {"deny": ["Edit(src/payload-types.ts)", "Edit(notes.txt)"]}}
            """;
        private static final Consumer SITE = prepared();
        private static final Execution BUILD = withoutPlaceholders();
        private static final Optional<String> ESLINT = SITE.read("eslint.config.mjs");
        private static final Optional<String> SETTINGS = SITE.read(SETTINGS_FILE);

        // Copies the fixture, wires it to this harness version, installs it, generates the Payload files as a project
        // commits them, writes the managed files and commits the result. The fixture keeps its manifests as
        // package.json.fixture and pom.xml.fixture, so the repository never reads it as a node project or a module.
        @SneakyThrows
        private static Consumer prepared() {
            Consumer site = Consumer.empty("payload-site").copyFrom(Harness.fixture("payload/site"), ".");
            for (String stored : List.of(MANIFEST, "pom.xml")) {
                site.move(stored + FIXTURE_SUFFIX, stored).version(stored);
            }
            Packages.REGISTRY.install(site);
            generated(site);
            site.write(SETTINGS_FILE, STALE_SETTINGS);
            site.git("init", "--quiet", "--initial-branch=main").git("config", "user.name", "Fixture")
                .git("config", "user.email", "fixture@example.invalid");
            Execution assets = site.maven("payload_assets", PLACEHOLDERS, "--quiet", "airness:assets-sync");
            succeeded(site, assets);
            return site.commit(
                "test(it): create the payload site fixture",
                "The fixture proves the Payload stack against a real Payload application."
            );
        }

        // Generates the Payload types and import map as a project commits them.
        private static void generated(Consumer site) throws IOException {
            for (String generator : List.of("types", "importmap")) {
                require(
                    site, "payload_" + generator, PLACEHOLDERS,
                    List.of(Harness.onPath("node").toString(), "node_modules/payload/bin.js", "generate:" + generator)
                );
            }
        }

        // Builds with the placeholders removed from the environment, through env -u, because the conforming build must
        // reach its settings the way a deployment does and not through what the case exported for the defect builds.
        private static Execution withoutPlaceholders() {
            Stream<String> unset = PLACEHOLDERS.keySet().stream().sorted().flatMap(name -> Stream.of("-u", name));
            List<String> command = Stream.of(
                Stream.of("env"), unset, Stream.of("mvn", "--batch-mode", "--no-transfer-progress", "clean", "verify")
            ).flatMap(stream -> stream).toList();
            return Execution.run(
                "payload_site", SITE.directory(), Map.of("MAVEN_ARGS", Harness.mavenArguments()), command
            );
        }
    }

    private static final class Defective {

        private static final Consumer SITE = planted(PayloadBrowser.checkedSite());
        private static final Execution REPORT = SITE.maven(
            "payload_report", PLACEHOLDERS, "verify", "-Dairness.enforce=false"
        );
        // One enforcing build of the defective tree proves the findings fail it. It stops at the first, preflight.
        // That a post-integration-test gate's finding fails an enforcing build is node-gate's generic proof.
        private static final Execution ENFORCED = SITE.maven("payload_enforced", PLACEHOLDERS, "verify");

        // Plants one defect per Payload gate, each read by its own gate only, so none can mask another.
        @SneakyThrows
        private static Consumer planted(Consumer site) {
            require(
                site, "payload_plant_manifest", Map.of(),
                List.of("python3", script("plant-manifest.py"), path(site, MANIFEST), MISMATCHED_VERSION)
            );
            Packages.REGISTRY.install(site);
            site.copyFrom(Harness.fixture("payload/defects"), ".");
            List<String> edited = Stream.of(
                "src/payload.config.ts", "src/collections/Posts.ts", "src/lib/environment.ts", "src/payload-types.ts",
                "src/app/(payload)/admin/importMap.js"
            ).map(file -> path(site, file)).toList();
            require(
                site, "payload_plant_sources", Map.of(),
                Stream.concat(Stream.of("python3", script("plant-sources.py")), edited.stream()).toList()
            );
            return site;
        }

        private static String path(Consumer site, String relative) {
            return site.directory().resolve(relative).toString();
        }
    }
}
