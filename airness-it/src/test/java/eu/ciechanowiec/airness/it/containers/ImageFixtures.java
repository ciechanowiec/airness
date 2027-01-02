package eu.ciechanowiec.airness.it.containers;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.Harness;
import eu.ciechanowiec.airness.it.NodeProjectSteps;
import eu.ciechanowiec.airness.it.NpmRegistry;
import eu.ciechanowiec.airness.it.PomEdits;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;

/**
 * The image gate against a real daemon and a real application: a node server whose image migrates the empty database
 * it is given and then serves. Its own wrapper migrates the database before every other gate, as a governed
 * project's does, so only the image gate's empty services can tell an image that migrates at startup from one that
 * does not.
 *
 * <p>One case after another rewrites the fixture's Dockerfile, server or settings and commits them, so every build of
 * it is run once and in that order, each seeing what the cases before it left. Beside each build a case reads, the
 * holder keeps what the case read right after it: the gate's log and evidence, which a later build overwrites, and
 * the images the gate tagged that were left once that build was over.
 */
@UtilityClass
final class ImageFixtures {

    private static final String QUIET = "--quiet";
    private static final String EXTENDED = "-Pextended";
    private static final String GATE = "airness:node-gate@node-gate-image";
    private static final String DOCKERFILE = "Dockerfile";
    private static final String SERVER = "src/server.ts";
    private static final String PACKAGE = "package.json";
    private static final String LOGS = "target/airness/node-logs";
    private static final String GATE_LOG = "gate-image[.]log";
    private static final String USER = "USER 1000:1000\n";

    private static final String POM = """
        <project xmlns="http://maven.apache.org/POM/4.0.0">
            <modelVersion>4.0.0</modelVersion>

            <parent>
                <groupId>eu.ciechanowiec</groupId>
                <artifactId>airness-parent-node</artifactId>
                <version>@AIRNESS_VERSION@</version>
            </parent>

            <groupId>org.sample</groupId>
            <artifactId>image-contract</artifactId>
            <version>1.0.0</version>
            <packaging>pom</packaging>

            <properties>
                <airness.package.root>org.sample</airness.package.root>
            </properties>
        </project>
        """;

    private static final String MEMBER_PACKAGE = """
        {
          "name": "fixture-web",
          "private": true,
          "license": "LicenseRef-Proprietary",
          "type": "module"
        }
        """;

    private static final String MEMBER_DOCKERFILE = """
        FROM node:26.8.2-alpine@sha256:ef24c5053d50fdc3e4e56eb4e7ddb7861874ab0fdc797046ba897581deb8e868
        WORKDIR /app
        COPY pnpm-workspace.yaml ./
        COPY web/package.json ./web/
        USER 1000:1000
        CMD ["node", "--version"]
        """;

    // The stage that installs holds the harness, which this build never published, and the image takes its manifest
    // along as the proof.
    private static final String INSTALLING_STAGE = """
        FROM node:26.8.2-alpine@sha256:ef24c5053d50fdc3e4e56eb4e7ddb7861874ab0fdc797046ba897581deb8e868 AS installed
        WORKDIR /app
        RUN npm install --global pnpm@%s
        COPY . .
        RUN pnpm install --frozen-lockfile --ignore-scripts
        """.formatted(NodeProjectSteps.pinned("pnpm"));

    private static final String REPOSITORY_SERVED = """
          if (request.headers.host !== new URL(origin).host) {
            response.writeHead(421, { 'cache-control': 'no-store' })
            response.end()
            return
          }
          if (request.url === '/.git/config') {
            response.writeHead(200, { 'content-type': 'text/plain', 'cache-control': 'no-store' })
            response.end('[core]\\n\\trepositoryformatversion = 0\\n\\tfilemode = true\\n\\tbare = false\\n')
            return
          }
        """;

    // Serves the source map of its script, answers one malformed request with a stack trace and another as a fault.
    private static final String LEAKING = """
          const answered = (status: number, type: string, body: string): void => {
            response.writeHead(status, { 'content-type': type, 'cache-control': 'no-store' })
            response.end(body)
          }
          if (request.method === 'POST') {
            answered(500, 'text/plain', String(new Error('the body cannot be read').stack))
            return
          }
          if (request.method === 'PUT') {
            answered(500, 'text/plain', 'Internal Server Error')
            return
          }
          if (request.url === '/') {
            answered(200, 'text/html', '<!doctype html><title>Greetings</title><script src="/app.js"></script>')
            return
          }
          if (request.url === '/app.js') {
            answered(200, 'text/javascript', 'greet()\\n//# sourceMappingURL=app.js.map')
            return
          }
          if (request.url === '/app.js.map') {
            answered(200, 'application/json', '{"version":3,"sources":["greet.ts"],"mappings":"AAAA"}')
            return
          }
        """;

    private static final String BODY
        = "The real application proves the image gate against the installed harness and a real daemon.";

    /**
     * A build of the image fixture, every build of it run on first use.
     *
     * @param id the build's execution id
     * @return the finished build
     * @throws IllegalArgumentException when no build of the image fixture has the id
     */
    static Execution execution(String id) {
        return Optional.ofNullable(Run.BY_ID.get(id))
            .orElseThrow(() -> new IllegalArgumentException("the image fixture has no build " + id));
    }

    /**
     * The images the gate tagged that were left once a build of the image fixture was over, every build of it run on
     * first use.
     *
     * @param id the build's execution id
     * @return the images left behind, empty when none was
     * @throws IllegalArgumentException when no case asked after the images of that build
     */
    static List<String> imagesLeftAfter(String id) {
        return Optional.ofNullable(Run.LEFT.get(id))
            .orElseThrow(() -> new IllegalArgumentException("no case asked after the images of build " + id));
    }

    /**
     * The gate's log of the passing image, as it was right after the build that booted it.
     *
     * @return its text, or nothing when the gate wrote none
     */
    static Optional<String> bootLog() {
        return Run.BOOT_LOG;
    }

    /**
     * The gate's list of the system packages of the passing image, as it was right after the build that booted it.
     *
     * @return its text, or nothing when the gate wrote none
     */
    static Optional<String> bootEvidence() {
        return Run.BOOT_EVIDENCE;
    }

    /**
     * The gate's log of the workspace member's image, as it was right after the build that booted it.
     *
     * @return its text, or nothing when the gate wrote none
     */
    static Optional<String> memberLog() {
        return Run.MEMBER_LOG;
    }

    /**
     * The gate's log of the image that installs the harness, as it was right after the build that booted it.
     *
     * @return its text, or nothing when the gate wrote none
     */
    static Optional<String> installedLog() {
        return Run.INSTALLED_LOG;
    }

    private static final class Run {

        private static final Consumer CONSUMER = recorded(prepared(), "an image that migrates at startup");
        private static final Execution BOOTS = CONSUMER.maven("image_boots", EXTENDED, GATE);
        // A gate that passes leaves its output in its own log rather than replaying it into the build's.
        private static final Optional<String> BOOT_LOG = ContainerSteps.firstFile(CONSUMER, LOGS, GATE_LOG);
        private static final List<String> BOOTS_LEFT = ContainerSteps.imagesLeft();
        private static final Optional<String> BOOT_EVIDENCE = ContainerSteps.firstFile(
            CONSUMER, "target/airness/node", "image-Dockerfile[.]json"
        );
        // The fixture's base is a release of node:26 whose Alpine packages have fixes a newer release ships, so the
        // report names the FROM line that takes it. Report-only mode lets the run finish with the finding it names.
        private static final Execution REPORT = CONSUMER.maven(
            "image_report", EXTENDED, "-Dairness.enforce=false", GATE, "airness:compliance-report"
        );
        private static final List<String> REPORT_LEFT = ContainerSteps.imagesLeft();
        private static final Execution UPGRADE = CONSUMER
            .edit(DOCKERFILE, dockerfile -> dockerfile + "RUN apk upgrade --no-cache\n")
            .maven("image_upgrade", "airness:dockerfile-upgrades");
        // An image that names no user inherits root from its base, which every pinned Node.js base runs as.
        private static final Execution ROOT = recorded(
            CONSUMER.git("checkout", QUIET, "--", DOCKERFILE).edit(DOCKERFILE, replacing(USER, "")),
            "an image that runs as root"
        ).maven("image_root", EXTENDED, GATE);
        private static final List<String> ROOT_LEFT = ContainerSteps.imagesLeft();
        // The node user owns its home directory, so the write below succeeds in any container but one whose root
        // filesystem is read-only. Declaring the directory a volume, which keeps its owner, is the repair.
        private static final Execution READONLY = recorded(
            restored("an image that runs as its unprivileged user again").edit(
                DOCKERFILE, replacing(
                    "CMD [\"node\", \"src/server.ts\"]\n",
                    "CMD [\"sh\", \"-c\", \"touch /home/node/started && exec node src/server.ts\"]\n"
                )
            ),
            "an image that writes to its home directory"
        ).maven("image_readonly", EXTENDED, GATE);
        private static final Execution VOLUME = recorded(
            CONSUMER.edit(DOCKERFILE, replacing(USER, "VOLUME /home/node\n" + USER)),
            "an image that writes to the volume it declares"
        ).maven("image_volume", EXTENDED, GATE);
        private static final List<String> VOLUME_LEFT = ContainerSteps.imagesLeft();
        private static final String HANDLER
            = "createServer((request: IncomingMessage, response: ServerResponse): void => {\n";
        // The image boots and answers as it should, and only the scan asks for an address nobody meant to serve.
        private static final Execution SCANNED = recorded(
            restored("an image that declares no volume again").edit(
                SERVER, replacing(HANDLER, HANDLER + REPOSITORY_SERVED)
            ),
            "an image that serves its Git repository"
        ).maven("image_scanned", EXTENDED, GATE);
        private static final List<String> SCANNED_LEFT = ContainerSteps.imagesLeft();
        private static final Execution EXEMPTED = recorded(
            CONSUMER.edit(
                PACKAGE, replacing(
                    "\"serve\": \"serve\",", "\"serve\": \"serve\", \"scanExemptions\": [{ \"pattern\": "
                        + "\"git-config /.git/config\", \"reason\": \"a page of the manual\" }],"
                )
            ),
            "an image whose match of the scan is exempted"
        ).maven("image_exempted", EXTENDED, GATE);
        private static final Execution LEAKED = recorded(
            restored("an image that exempts nothing again").edit(SERVER, replacing(HANDLER, HANDLER + LEAKING)),
            "an image that gives away its sources and its failures"
        ).maven("image_leaked", EXTENDED, GATE);
        // A SNAPSHOT harness is on no registry a Docker build reaches, so the gate serves it to the build itself.
        private static final Execution INSTALLED = recorded(
            restored("an image that gives nothing away again").edit(
                DOCKERFILE, dockerfile -> INSTALLING_STAGE + dockerfile.replace(
                    USER, "COPY --from=installed /app/node_modules/@airness/node/package.json ./harness.json\n" + USER
                )
            ),
            "an image that installs the unpublished harness"
        ).maven("image_installed", EXTENDED, GATE);
        private static final Optional<String> INSTALLED_LOG = ContainerSteps.firstFile(CONSUMER, LOGS, GATE_LOG);
        private static final List<String> INSTALLED_LEFT = ContainerSteps.imagesLeft();
        // Without Cache-Control a CDN in front of the image applies its own default lifetime, so the gate fails the
        // image whose answers declare none, wherever it answers.
        private static final Execution UNCACHED = recorded(
            restored("an image that writes nothing again").edit(
                SERVER, replacing(
                    "{ 'content-type': 'text/plain', 'cache-control': 'no-store' }", "{ 'content-type': 'text/plain' }"
                )
            ),
            "an image whose answer declares no caching"
        ).maven("image_uncached", EXTENDED, GATE);
        private static final List<String> UNCACHED_LEFT = ContainerSteps.imagesLeft();
        private static final Execution UNMIGRATED = recorded(
            recorded(
                CONSUMER.git("checkout", QUIET, "HEAD~1", "--", SERVER),
                "an image whose answers declare their caching again"
            ).edit(SERVER, replacing("import { migrate } from './migrate.ts'\n", ""))
                .edit(SERVER, replacing("await migrate(databaseUrl)\n", "")),
            "an image that never migrates"
        ).maven("image_unmigrated", EXTENDED, GATE);
        private static final List<String> UNMIGRATED_LEFT = ContainerSteps.imagesLeft();
        private static final Execution UNBUILT = recorded(
            CONSUMER.git("checkout", QUIET, "HEAD~1", "--", SERVER)
                .edit(DOCKERFILE, replacing("COPY src ./src\n", "COPY src ./src\nCOPY public ./public\n")),
            "a Dockerfile that copies a directory the build never made"
        ).maven("image_unbuilt", EXTENDED, GATE);
        private static final Execution ABSENT = recorded(
            CONSUMER.git("rm", QUIET, DOCKERFILE), "a project without a Dockerfile"
        ).maven("image_absent", EXTENDED, GATE);
        // A member of a pnpm workspace installs by the lockfile and workspace file at the project's root, so its
        // image builds with the node project's directory as the context and names its own files from there.
        private static final Execution MEMBER = recorded(
            CONSUMER.write("web/package.json", MEMBER_PACKAGE).write("web/Dockerfile", MEMBER_DOCKERFILE)
                .edit("pnpm-workspace.yaml", workspace -> workspace + "\npackages:\n  - web\n"),
            "a workspace member whose image reads the workspace file"
        ).maven("image_member", EXTENDED, GATE);
        private static final Optional<String> MEMBER_LOG = ContainerSteps.firstFile(CONSUMER, LOGS, GATE_LOG);
        private static final List<String> MEMBER_LEFT = ContainerSteps.imagesLeft();
        private static final Map<String, Execution> BY_ID = Stream.of(
            BOOTS, REPORT, UPGRADE, ROOT, READONLY, VOLUME, SCANNED, EXEMPTED, LEAKED, INSTALLED, UNCACHED, UNMIGRATED,
            UNBUILT, ABSENT, MEMBER
        ).collect(Collectors.toUnmodifiableMap(Execution::id, Function.identity()));
        private static final Map<String, List<String>> LEFT = Map.of(
            BOOTS.id(), BOOTS_LEFT, REPORT.id(), REPORT_LEFT, ROOT.id(), ROOT_LEFT, VOLUME.id(), VOLUME_LEFT,
            SCANNED.id(), SCANNED_LEFT, INSTALLED.id(), INSTALLED_LEFT, UNCACHED.id(), UNCACHED_LEFT, UNMIGRATED.id(),
            UNMIGRATED_LEFT, MEMBER.id(), MEMBER_LEFT
        );

        // The managed ignore files keep the installed dependencies out of the commit and the build context, and the
        // registry's .npmrc out of the commit, as in a governed project.
        @SneakyThrows
        private static Consumer prepared() {
            Consumer fixture = Consumer.empty("node-image").copyFrom(Harness.fixture("node-image"), ".")
                .version(PACKAGE);
            NpmRegistry.shared().install(fixture);
            return fixture.write("pom.xml", POM).edit("pom.xml", pom -> PomEdits.ownMetadata(pom, "image-contract"))
                .git("init", QUIET, "--initial-branch=main").git("config", "user.name", "Fixture")
                .git("config", "user.email", "fixture@example.invalid")
                .prepare("image-assets", QUIET, "airness:assets-sync");
        }

        private static Consumer recorded(Consumer fixture, String what) {
            return fixture.commit("test(image): record " + what, BODY);
        }

        // Commits the Dockerfile, the server and the settings the fixture started with, so the next case begins from
        // the image that passes.
        private static Consumer restored(String what) {
            Execution first = CONSUMER.run("image_first_commit", List.of("git", "rev-list", "--max-parents=0", "HEAD"));
            String commit = first.lines().stream().findFirst()
                .orElseThrow(() -> new IllegalStateException("the image fixture has no first commit: " + first));
            return recorded(CONSUMER.git("checkout", QUIET, commit, "--", DOCKERFILE, SERVER, PACKAGE), what);
        }

        // Replaces a text the fixture must hold, and stops the case when the text is gone.
        private static UnaryOperator<String> replacing(String literal, String replacement) {
            return text -> {
                if (!text.contains(literal)) {
                    throw new IllegalStateException("the image fixture no longer holds " + literal);
                }
                return text.replace(literal, replacement);
            };
        }
    }
}
