package eu.ciechanowiec.airness.it.node;

import eu.ciechanowiec.airness.it.Harness;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.stream.Stream;
import lombok.SneakyThrows;

/**
 * The registry airness-node keeps under {@code .airness}, started in the background on tarballs of the case's
 * choosing, which writes the port it serves on into its port file once it serves or exits when it refuses to start.
 * It never outlives the wait for either, so a helper that should have refused cannot hang the suite.
 */
final class LockRegistry implements AutoCloseable {

    private static final String SCRIPT = "airness-node/.airness/npm-registry.py";
    private static final Duration STARTUP = Duration.ofSeconds(30);
    private static final Duration POLL = Duration.ofMillis(200);

    private final Process process;
    private final Path portFile;

    private LockRegistry(Process process, Path portFile) {
        this.process = process;
        this.portFile = portFile;
    }

    /**
     * Starts the helper and waits until it serves, exits, or the startup time passes.
     *
     * @param directory the directory its port file and its log are written in
     * @param name      the name of its port file and its log, before {@code .port} and {@code .log}
     * @param arguments its arguments beside the port file, such as each {@code --fresh} tarball and a lockfile
     * @return the started helper, which closing stops
     * @throws IOException when it cannot be started
     */
    static LockRegistry start(Path directory, String name, List<String> arguments) throws IOException {
        Path portFile = directory.resolve(name + ".port");
        Path log = directory.resolve(name + ".log");
        List<String> command = Stream.concat(
            Stream.of("python3", Harness.repository().resolve(SCRIPT).toString(), "--port-file", portFile.toString()),
            arguments.stream()
        ).toList();
        Process started = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log.toFile()).start();
        LockRegistry helper = new LockRegistry(started, portFile);
        helper.awaitStartup();
        return helper;
    }

    /**
     * What became of the helper by the end of the wait: {@code served}, {@code refused} for an exit with an error
     * before it wrote its port file, {@code exited with 0}, {@code wrote its port file and exited}, or
     * {@code neither served nor exited}.
     *
     * @return the outcome
     */
    String outcome() {
        if (this.process.isAlive()) {
            return this.serves() ? "served" : "neither served nor exited";
        }
        return this.process.exitValue() == 0 ? "exited with 0" : this.failure();
    }

    /**
     * The port it serves on.
     *
     * @return the port, empty when it wrote none
     * @throws IOException when the port file cannot be read
     */
    String port() throws IOException {
        return this.serves() ? Files.readString(this.portFile).strip() : "";
    }

    /**
     * Stops the helper and waits for its end.
     */
    @Override
    @SneakyThrows
    public void close() {
        this.process.destroy();
        this.process.waitFor();
    }

    private String failure() {
        return Files.exists(this.portFile) ? "wrote its port file and exited" : "refused";
    }

    private void awaitStartup() throws IOException {
        Instant deadline = Instant.now().plus(STARTUP);
        boolean waiting = true;
        while (waiting) {
            waiting = !this.serves() && Instant.now().isBefore(deadline) && !this.exitedWithin();
        }
    }

    // A wait on the process's own end, bounded by the poll interval, so the loop rereads the port file between waits.
    private boolean exitedWithin() throws IOException {
        try {
            return this.process.waitFor(POLL);
        } catch (InterruptedException exception) {
            this.process.destroyForcibly();
            Thread.currentThread().interrupt();
            throw new IOException("the wait for the lock registry was interrupted", exception);
        }
    }

    @SneakyThrows
    private boolean serves() {
        return Files.isRegularFile(this.portFile) && Files.size(this.portFile) > 0;
    }
}
