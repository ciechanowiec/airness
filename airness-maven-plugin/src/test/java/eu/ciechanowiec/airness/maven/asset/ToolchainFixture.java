package eu.ciechanowiec.airness.maven.asset;

import eu.ciechanowiec.airness.maven.ArchiveServer;
import eu.ciechanowiec.airness.maven.ArchiveServer.Entry;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import lombok.SneakyThrows;

/**
 * A repository holding the installer the toolchain manifest ships with, beside a manifest of one tool, {@code kit},
 * whose archive a local server holds, on a platform a stand-in {@code uname} names. The home the installer writes
 * to has a path with a space and a quote, which every setting the installer prints has to survive.
 */
final class ToolchainFixture implements AutoCloseable {

    static final String ARCHIVE = "/dist/kit-1.0.0.tar.gz";

    private static final String INSTALLER = "/airness/files/generic/.airness/toolchain.sh.asset";
    private static final Duration TIMEOUT = Duration.ofMinutes(1);
    private static final String MIRROR = "AIRNESS_TOOLCHAIN_MIRROR";
    // The installer names its toolchain directory with this many hex digits of the digest.
    private static final int DIGEST_DIGITS = 16;

    private final Path workspace;
    private final ArchiveServer server;
    private final Path repository;
    private final Path home;
    private final Path stand;
    private final byte[] archive;
    private final Map<String, String> mirror;

    @SneakyThrows
    ToolchainFixture(Path workspace) {
        this.workspace = workspace;
        this.mirror = new HashMap<>();
        this.server = new ArchiveServer();
        this.repository = workspace.resolve("repository");
        Files.createDirectories(this.repository.resolve(".airness"));
        this.home = Files.createDirectories(workspace.resolve("it's home"));
        this.stand = Files.createDirectories(workspace.resolve("stand"));
        List<Entry> entries = List.of(
            Entry.directory("kit-1.0.0/"),
            Entry.executable("kit-1.0.0/home/bin/kit", "#!/bin/sh\necho \"kit $*\"\n")
        );
        this.archive = ArchiveServer.archive(entries);
        this.server.serve(ARCHIVE, this.archive);
        try (
            InputStream script = Objects.requireNonNull(
                ToolchainFixture.class.getResourceAsStream(INSTALLER), "the installer is missing from the classpath"
            )
        ) {
            Files.write(this.installer(), script.readAllBytes());
        }
        this.pin(this.archiveSha256());
        this.platform("Linux", "x86_64");
    }

    Path installer() {
        return this.repository.resolve(".airness/toolchain.sh");
    }

    Path manifest() {
        return this.repository.resolve(".airness/toolchain.properties");
    }

    byte[] archive() {
        return this.archive.clone();
    }

    String archiveSha256() {
        return ArchiveServer.sha256(this.archive);
    }

    ArchiveServer server() {
        return this.server;
    }

    // Pins the served archive for linux-x64 alone, and an archive no server holds for every other platform.
    void pin(String sha256) {
        this.pin(sha256, List.of());
    }

    // Pins kit as above, followed by the further manifest lines given, which pin tools of their own.
    @SneakyThrows
    void pin(String sha256, List<String> further) {
        String kit = String.join(
            "\n",
            "# A toolchain of kit and the tools that follow it",
            "kit.version=1.0.0",
            "kit.license=MIT",
            "kit.base=" + this.server.uri("/dist/"),
            "kit.archive=kit-1.0.0-macos.tar.gz",
            "kit.archive.linux-x64=kit-1.0.0.tar.gz",
            "kit.sha256=" + sha256,
            "kit.home=home",
            "kit.variable=KIT_HOME",
            ""
        );
        String lines = further.stream().map(line -> line + "\n").collect(Collectors.joining());
        Files.writeString(this.manifest(), kit + lines);
    }

    // A uname that prints the given system for `uname -s` and the given machine for `uname -m`.
    @SneakyThrows
    void platform(String system, String machine) {
        Path uname = this.stand.resolve("uname");
        String script = String.join(
            "\n",
            "#!/bin/sh",
            "case \"$1\" in",
            "    -s) echo '" + system + "' ;;",
            "    -m) echo '" + machine + "' ;;",
            "    *) exit 1 ;;",
            "esac",
            ""
        );
        Files.writeString(uname, script);
        if (!uname.toFile().setExecutable(true)) {
            throw new IllegalStateException("The stand-in uname could not be made executable: " + uname);
        }
    }

    // The toolchain directory the installer names by the digest of the manifest and of itself.
    @SneakyThrows
    Path toolchain() {
        byte[] manifest = Files.readAllBytes(this.manifest());
        byte[] script = Files.readAllBytes(this.installer());
        byte[] both = new byte[manifest.length + script.length];
        System.arraycopy(manifest, 0, both, 0, manifest.length);
        System.arraycopy(script, 0, both, manifest.length, script.length);
        String digest = ArchiveServer.sha256(both).substring(0, DIGEST_DIGITS);
        return this.home.resolve(".airness/toolchain").resolve(digest);
    }

    // Names a mirror to every later run, which no run inherits from the machine running the tests otherwise.
    void mirror(String address) {
        this.mirror.put(MIRROR, address);
    }

    InstallerRun run(String... arguments) {
        List<String> command = new ArrayList<>(List.of("sh", this.installer().toString()));
        command.addAll(List.of(arguments));
        return this.execute(command);
    }

    InstallerRun shell(String script) {
        return this.execute(List.of("sh", "-c", script));
    }

    @Override
    public void close() {
        this.server.close();
    }

    @SneakyThrows
    private InstallerRun execute(List<String> command) {
        ProcessBuilder builder = new ProcessBuilder(command).directory(this.repository.toFile());
        Map<String, String> environment = builder.environment();
        environment.put("HOME", this.home.toString());
        environment.put("PATH", this.stand + ":" + Optional.ofNullable(System.getenv("PATH")).orElse(""));
        environment.remove(MIRROR);
        environment.putAll(this.mirror);
        Path output = Files.createTempFile(this.workspace, "output", ".txt");
        Path error = Files.createTempFile(this.workspace, "error", ".txt");
        Process process = builder.redirectOutput(output.toFile()).redirectError(error.toFile()).start();
        if (!process.waitFor(TIMEOUT)) {
            process.destroyForcibly();
            throw new IllegalStateException("The installer did not finish within " + TIMEOUT + ": " + command);
        }
        return new InstallerRun(process.exitValue(), Files.readString(output), Files.readString(error));
    }
}
