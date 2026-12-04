package eu.ciechanowiec.airness.maven.starter;

import com.fasterxml.jackson.databind.ObjectMapper;
import eu.ciechanowiec.airness.governance.node.PackageManifest;
import eu.ciechanowiec.airness.maven.LocalRepository;
import eu.ciechanowiec.airness.maven.java.SourceFormattingMojo;
import eu.ciechanowiec.airness.maven.node.AbstractNodeMojo;
import eu.ciechanowiec.airness.maven.node.LocalHarnessRegistry;
import eu.ciechanowiec.airness.maven.node.project.PackageManifests;
import eu.ciechanowiec.airness.maven.npm.NodeTools;
import eu.ciechanowiec.airness.maven.report.evidence.SpdxLicenses;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Year;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.jspecify.annotations.Nullable;

/**
 * Makes a new application from an Airness starter, ready for its first verification.
 *
 * <p>It runs outside any project. It writes the starter into a new directory under the names it is given,
 * together with the files every starter shares, such as the guideline-review agent skill, starts a Git
 * repository there, runs assets-init, so the managed files come from this same harness, writes the
 * first lockfile, and commits the result as the repository's first commit. A released harness's npm packages
 * install from the public registry. A SNAPSHOT harness's packages are never published, so the lockfile is written
 * against the ones the starter declares, installed in the local Maven repository and served by a loopback
 * registry. Its own logs stay under the application's ignored target directory.
 *
 * <p>Outside a project a parameter can come from the command line alone, so each is read there:
 * {@code -Dairness.groupId}, {@code -Dairness.artifactId}, {@code -Dairness.organization} and {@code -Dairness.url},
 * and optionally {@code -Dairness.package}, {@code -Dairness.name}, {@code -Dairness.license}, which is
 * {@code LicenseRef-Proprietary} unless it is set, {@code -Dairness.directory} and {@code -Dairness.starter}, which
 * is {@code spring-boot} unless it is set. The organization, the address and the license become the application's
 * own metadata, so its pom inherits none from Airness.
 */
@Mojo(name = "new", aggregator = true, requiresProject = false, threadSafe = true)
public final class NewMojo extends AbstractMojo {

    private static final Duration COMMAND_LIMIT = Duration.ofMinutes(30);
    private static final String LOGS = "target/airness-new";

    // The id of this plugin as Maven resolved it, group, artifact and version, so assets-init runs from the same
    // harness that wrote the starter.
    @Parameter(defaultValue = "${plugin.id}", readonly = true, required = true)
    private @Nullable String plugin;

    @Parameter(defaultValue = "${session}", readonly = true, required = true)
    private @Nullable MavenSession session;

    @Override
    public void execute() throws MojoExecutionException, MojoFailureException {
        StarterRequest request = StarterRequest.of(
            this.session().getUserProperties(), Year.now(ZoneId.systemDefault())
        );
        List<String> problems = request.problems(SpdxLicenses.current());
        if (!problems.isEmpty()) {
            throw new MojoFailureException(String.join(System.lineSeparator(), problems));
        }
        this.requireMachine();
        Path destination = this.destination(request);
        StarterDestination site = StarterDestination.of(destination);
        boolean made = false;
        try {
            this.make(request, destination);
            made = true;
        } catch (IOException exception) {
            throw new MojoExecutionException(
                "Could not make " + destination + " from the " + this.starter() + " starter: "
                    + exception.getMessage() + System.lineSeparator() + "The output of the step that failed is"
                    + " printed above, and what the goal wrote is removed, so the same command can run again.",
                exception
            );
        } finally {
            if (!made) {
                this.clear(site);
            }
        }
    }

    // Git's identity and a SNAPSHOT harness's interpreter are asked for before a file is written.
    private void requireMachine() throws MojoFailureException {
        List<String> missing = StarterPreflight.problems(
            StarterCopy.snapshot(this.version()),
            command -> StarterPreflight.refusal(Path.of(this.session().getExecutionRootDirectory()), command)
        );
        if (!missing.isEmpty()) {
            throw new MojoFailureException(String.join(System.lineSeparator(), missing));
        }
    }

    private void make(StarterRequest request, Path destination) throws IOException {
        this.write(request, destination);
        // The harness reads a project through Git, so the repository exists before assets-init reads it.
        this.run(List.of("git", "init", "--quiet", "--initial-branch=main"), destination, "git-init.log");
        this.run(this.assetsInit(), destination, "assets-init.log");
        this.lock(destination);
        this.commit(request, destination);
        this.getLog().info(
            "Made " + request.name() + " in " + destination + ". Run mvn clean verify there for its first verdict."
        );
        this.getLog().info(
            "Extended verification never fetches the browsers it starts, so fetch them there before its first "
                + "run: " + browsers(destination)
        );
    }

    // A failed attempt leaves nothing behind that a second attempt would refuse. Removing it never hides the failure,
    // so a removal that fails is reported beside it rather than in its place.
    private void clear(StarterDestination site) {
        try {
            site.clear();
        } catch (IOException exception) {
            this.getLog().error(
                "Could not remove what the goal wrote into " + site.path() + " (" + exception.getMessage()
                    + "); remove it before running the goal again"
            );
        }
    }

    // The image of the installed node harness's pinned browsers and the compliance report browser, as commands.
    private static String browsers(Path destination) throws IOException {
        Path manifest = destination.resolve("node_modules/@airness/node/package.json");
        String image = Files.isRegularFile(manifest)
            ? new ObjectMapper().readTree(manifest.toFile()).path("airness").path("browserImage").asText("") : "";
        return Stream.of(image.isEmpty() ? "" : "docker pull " + image, "mvn airness:report-browser-install")
            .filter(command -> !command.isEmpty())
            .collect(Collectors.joining(" and "));
    }

    private Path destination(StarterRequest request) throws MojoFailureException {
        Path root = Path.of(this.session().getExecutionRootDirectory());
        Path chosen = StarterRequest.given(this.session().getUserProperties(), "directory")
            .map(root::resolve)
            .orElseGet(() -> root.resolve(request.artifactId()))
            .toAbsolutePath()
            .normalize();
        if (Files.exists(chosen) && !empty(chosen)) {
            throw new MojoFailureException(
                chosen + " already exists and is not empty. Name a new directory with -Dairness.directory."
            );
        }
        return chosen;
    }

    private void write(StarterRequest request, Path destination) throws IOException {
        try (StarterTemplate template = StarterTemplate.open(NewMojo.class.getClassLoader(), this.starter())) {
            StarterCopy.write(template.root(), destination, request, this.version());
        }
        // The files every starter carries alike are stored once beside the starters, so a starter never holds a
        // copy of what another holds too.
        try (StarterTemplate shared = StarterTemplate.shared(NewMojo.class.getClassLoader())) {
            StarterCopy.write(shared.root(), destination, request, this.version());
        }
        // The starter's imports are ordered for its own package, which the application's package can sort
        // elsewhere, and a longer package can wrap a line otherwise, so the copy is normalized as it is judged.
        SourceFormattingMojo.normalize(
            Stream.of("src/main/java", "src/test/java").map(destination::resolve).filter(Files::isDirectory).toList(),
            this.getLog(), destination.resolve("target").toString()
        );
        this.getLog().info("Wrote the " + this.starter() + " starter into " + destination);
    }

    // A build installs from a lockfile, and this writes the first one.
    private void lock(Path destination) throws IOException {
        if (StarterCopy.snapshot(this.version())) {
            this.lockAgainstLocalRegistry(destination);
        } else {
            this.install(destination);
        }
    }

    // The application's pom starts the same registry for every build of a SNAPSHOT harness. The registry serves
    // each harness package the starter declares, installed in the local repository.
    private void lockAgainstLocalRegistry(Path destination) throws IOException {
        List<Path> tarballs = LocalHarnessRegistry.tarballs(
            LocalRepository.of(this.session()).head(),
            PackageManifests.in(destination).map(PackageManifest::installed).orElse(Set.of()), this.version()
        );
        try (LocalHarnessRegistry _ = LocalHarnessRegistry.start(destination, tarballs, destination.resolve(LOGS))) {
            this.install(destination);
        }
    }

    private void install(Path destination) throws IOException {
        Path logs = destination.resolve(LOGS);
        NodeTools tools = AbstractNodeMojo.install(this.session(), this.getLog());
        Path log = logs.resolve("install.log");
        int exit = tools.pnpm(
            List.of("install", "--no-frozen-lockfile", "--ignore-scripts", "--ignore-pnpmfile"), destination, log,
            Map.of("pnpm_config_cache_dir", logs.resolve("pnpm-cache").toString())
        );
        if (exit != 0) {
            AbstractNodeMojo.replay(log, this.getLog());
            throw new IOException("pnpm install failed with exit " + exit + "; see " + log);
        }
    }

    private void commit(StarterRequest request, Path destination) throws IOException {
        this.run(List.of("git", "add", "--all"), destination, "git-add.log");
        this.run(
            List.of(
                "git", "commit", "--quiet", "--message",
                "feat: start " + request.name() + " from the Airness " + this.starter() + " starter",
                // The commit-history policy wants the reason for every change beyond a trivial one, the first
                // included, so the first commit says why the application starts from a starter.
                "--message",
                "The application begins from a starter that already passes Airness verification, so its first "
                    + "change is made on a working base rather than on an empty project. airness:new wrote the "
                    + "starter under the names of this application, ran assets-init and wrote the first lockfile."
            ),
            destination, "git-commit.log"
        );
    }

    private List<String> assetsInit() {
        LocalRepository repository = LocalRepository.of(this.session());
        Stream<String> tails = repository.tails().isEmpty()
            ? Stream.empty()
            : Stream.of(
                "-D%s=%s".formatted(
                    LocalRepository.TAIL, String.join(",", repository.tails().stream().map(Path::toString).toList())
                )
            );
        return Stream.of(
            Stream.of(
                Path.of(System.getProperty("maven.home"), "bin", "mvn").toString(), "--batch-mode",
                "--no-transfer-progress", "-Dmaven.repo.local=" + repository.head()
            ),
            tails,
            Stream.of(this.pluginId() + ":assets-init")
        ).flatMap(stream -> stream).toList();
    }

    private void run(List<String> command, Path destination, String logName) throws IOException {
        Path log = destination.resolve(LOGS).resolve(logName);
        Files.createDirectories(Objects.requireNonNull(log.getParent(), "a log lives in a directory"));
        Process process = new ProcessBuilder(command)
            .directory(destination.toFile())
            .redirectErrorStream(true)
            .redirectOutput(log.toFile())
            .start();
        int exit = finish(process, String.join(" ", command));
        if (exit != 0) {
            AbstractNodeMojo.replay(log, this.getLog());
            throw new IOException(String.join(" ", command) + " failed with exit " + exit + "; see " + log);
        }
    }

    private static int finish(Process process, String command) throws IOException {
        try {
            if (!process.waitFor(COMMAND_LIMIT)) {
                process.destroyForcibly();
                throw new IOException(command + " ran past " + COMMAND_LIMIT);
            }
            return process.exitValue();
        } catch (InterruptedException exception) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while running " + command, exception);
        }
    }

    private static boolean empty(Path chosen) throws MojoFailureException {
        try (Stream<Path> entries = Files.list(chosen)) {
            return entries.findAny().isEmpty();
        } catch (IOException exception) {
            throw new MojoFailureException(chosen + " exists and cannot be read as a directory", exception);
        }
    }

    private String starter() {
        return StarterRequest.given(this.session().getUserProperties(), "starter").orElse("spring-boot");
    }

    private String pluginId() {
        return Objects.requireNonNull(this.plugin, "Maven did not inject the plugin id");
    }

    private String version() {
        return this.pluginId().substring(this.pluginId().lastIndexOf(':') + 1);
    }

    private MavenSession session() {
        return Objects.requireNonNull(this.session, "Maven did not inject the current session");
    }
}
