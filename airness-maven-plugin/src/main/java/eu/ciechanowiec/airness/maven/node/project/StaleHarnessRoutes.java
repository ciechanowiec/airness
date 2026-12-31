package eu.ciechanowiec.airness.maven.node.project;

import eu.ciechanowiec.airness.governance.Repository;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * The lines of an {@code .npmrc} that route the harness packages to a registry on this machine that no longer runs.
 *
 * <p>The registry a SNAPSHOT build starts adds such a line and removes it as it stops, but a registry ended by
 * {@code SIGKILL} has no chance to, and a project that has since moved to a released harness no longer starts one
 * to replace it. While the line stands, pnpm fails every install with a refused connection, and the next process to
 * bind the port would serve the harness packages, so the line goes before the first install. A line whose port
 * answers stays, because it names a registry that serves the packages now: the one this build started, or one a
 * caller started, as the integration suite does. So does a line whose port leaves the connection waiting, because this
 * machine refuses a port nothing listens on at once, and only a listener too busy to accept keeps a caller waiting.
 * Every other line stays as it is written.
 */
public final class StaleHarnessRoutes {

    private static final String KEY = "@airness:registry";
    private static final String COMMENTS = "#;";
    private static final String LOCALHOST = "localhost";
    private static final Duration PROBE = Duration.ofSeconds(1);

    /**
     * Whether something listens at a host and port of this machine.
     */
    private final Predicate<InetSocketAddress> answering;

    StaleHarnessRoutes(Predicate<InetSocketAddress> answering) {
        this.answering = answering;
    }

    /**
     * The routes of this machine, each judged by whether something listens on its port.
     *
     * @return the routes
     */
    public static StaleHarnessRoutes onThisMachine() {
        return new StaleHarnessRoutes(StaleHarnessRoutes::answers);
    }

    /**
     * The line that routes the harness packages to a registry.
     *
     * @param registry the address of the registry
     * @return the line, as an {@code .npmrc} holds it
     */
    public static String line(URI registry) {
        return KEY + "=" + registry;
    }

    /**
     * Whether a file routes the harness packages to a registry, other than one on this machine that no longer runs.
     *
     * @param npmrc the {@code .npmrc}, which need not exist
     * @return whether a line of it names such a registry for the scope of the harness packages
     */
    public boolean routed(Path npmrc) {
        return Repository.readText(npmrc).stream().flatMap(String::lines)
            .anyMatch(line -> route(line) && !this.stale(line));
    }

    /**
     * Removes from a file each line that routes the harness packages to a registry on this machine that no longer
     * runs, and the file when nothing else is left in it.
     *
     * @param npmrc the {@code .npmrc}, which need not exist
     * @return the lines removed, in the order the file held them
     * @throws UncheckedIOException when the file cannot be read or rewritten
     */
    public List<String> forget(Path npmrc) {
        if (!Files.isRegularFile(npmrc)) {
            return List.of();
        }
        try {
            List<String> lines = Files.readAllLines(npmrc);
            List<String> stale = lines.stream().filter(this::stale).toList();
            if (!stale.isEmpty()) {
                NpmrcFile.write(npmrc, lines.stream().filter(line -> !stale.contains(line)).toList());
            }
            return stale;
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not rewrite " + npmrc, exception);
        }
    }

    private boolean stale(String line) {
        return route(line) && loopback(NpmrcLines.value(line.substring(line.indexOf('=') + 1)))
            .filter(address -> !this.answering.test(address))
            .isPresent();
    }

    private static boolean route(String line) {
        String setting = line.strip();
        int equals = setting.indexOf('=');
        // A key before the sign means the line holds at least two characters, so its first one can be read.
        return equals > 0 && COMMENTS.indexOf(setting.charAt(0)) < 0
            && KEY.equals(setting.substring(0, equals).strip());
    }

    private static Optional<InetSocketAddress> loopback(String address) {
        try {
            URI uri = new URI(address.strip());
            String host = Optional.ofNullable(uri.getHost()).orElse("").replace("[", "").replace("]", "");
            boolean local = "http".equalsIgnoreCase(uri.getScheme()) && loopbackHost(host) && uri.getPort() > 0;
            return local ? Optional.of(InetSocketAddress.createUnresolved(host, uri.getPort())) : Optional.empty();
        } catch (URISyntaxException _) {
            // A value that is no address routes nowhere this check can judge, so the line is left to pnpm.
            return Optional.empty();
        }
    }

    // The name of this machine, or an address literal of its loopback interface, of either protocol version.
    private static boolean loopbackHost(String host) {
        return LOCALHOST.equalsIgnoreCase(host) || loopbackLiteral(host);
    }

    private static boolean loopbackLiteral(String host) {
        try {
            return InetAddress.ofLiteral(host).isLoopbackAddress();
        } catch (IllegalArgumentException _) {
            // A host name is no address literal, and no name but localhost is known to mean this machine.
            return false;
        }
    }

    private static boolean answers(InetSocketAddress address) {
        try (Socket socket = new Socket()) {
            reach(socket, new InetSocketAddress(address.getHostString(), address.getPort()));
            return true;
        } catch (IOException _) {
            // A refused connection is what a registry that no longer runs gives.
            return false;
        }
    }

    private static void reach(Socket socket, InetSocketAddress address) throws IOException {
        try {
            socket.connect(address, Math.toIntExact(PROBE.toMillis()));
        } catch (SocketTimeoutException _) {
            // Only a listener whose queue is full, as on a busy machine, leaves a local connection waiting.
        }
    }
}
