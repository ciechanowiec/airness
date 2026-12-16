package eu.ciechanowiec.airness.maven.node.project;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

/**
 * The lines of an {@code .npmrc} that route the harness packages to a registry on this machine that no longer runs.
 *
 * <p>The registry a SNAPSHOT build starts adds such a line and removes it as it stops, but a registry ended by
 * {@code SIGKILL} has no chance to, and a project that has since moved to a released harness no longer starts one
 * to replace it. While the line stands, pnpm fails every install with a refused connection, and the next process to
 * bind the port would serve the harness packages, so the line goes before the first install. A line whose port
 * answers stays, because it names a registry that serves the packages now: the one this build started, or one a
 * caller started, as the integration suite does. Every other line stays as it is written.
 */
public final class StaleHarnessRoutes {

    /**
     * The npm scope of the harness packages.
     */
    public static final String SCOPE = "@airness";

    private static final String KEY = SCOPE + ":registry";
    private static final String COMMENTS = "#;";
    private static final String LOCALHOST = "localhost";
    private static final Duration PROBE = Duration.ofSeconds(1);

    private final Answering answering;

    StaleHarnessRoutes(Answering answering) {
        this.answering = answering;
    }

    /**
     * The routes of this machine, each judged by whether its port accepts a connection.
     *
     * @return the routes
     */
    public static StaleHarnessRoutes onThisMachine() {
        return new StaleHarnessRoutes(StaleHarnessRoutes::answers);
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
                rewrite(npmrc, lines.stream().filter(line -> !stale.contains(line)).toList());
            }
            return stale;
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not rewrite " + npmrc, exception);
        }
    }

    // The file keeps the lines left, or goes when nothing but blank lines is left.
    private static void rewrite(Path npmrc, List<String> kept) throws IOException {
        if (kept.stream().allMatch(String::isBlank)) {
            Files.delete(npmrc);
        } else {
            Files.write(npmrc, kept);
        }
    }

    private boolean stale(String line) {
        String setting = line.strip();
        int equals = setting.indexOf('=');
        boolean route = !setting.isEmpty() && COMMENTS.indexOf(setting.charAt(0)) < 0 && equals > 0
            && KEY.equals(setting.substring(0, equals).strip());
        return route && loopback(NpmrcLines.value(setting.substring(equals + 1)))
            .filter(address -> !this.answering.answers(address))
            .isPresent();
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
            socket.connect(new InetSocketAddress(address.getHostString(), address.getPort()), (int) PROBE.toMillis());
            return true;
        } catch (IOException _) {
            // A refused or unanswered connection is what a registry that no longer runs gives.
            return false;
        }
    }

    /**
     * Whether a registry answers at an address of this machine.
     */
    @FunctionalInterface
    interface Answering {

        /**
         * Whether something accepts a connection at the address.
         *
         * @param address the host and port
         * @return whether it answers
         */
        boolean answers(InetSocketAddress address);
    }
}
