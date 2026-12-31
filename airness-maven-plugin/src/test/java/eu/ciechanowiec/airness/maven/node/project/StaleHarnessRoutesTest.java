package eu.ciechanowiec.airness.maven.node.project;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.channels.SocketChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * A line that routes the harness packages to a registry on this machine that no longer runs goes before the first
 * install, so a project that a SNAPSHOT build's registry left it in installs from the registry it hid, and every
 * other line of the file stays.
 */
class StaleHarnessRoutesTest {

    private static final StaleHarnessRoutes NOTHING_ANSWERS = new StaleHarnessRoutes(_ -> false);
    private static final StaleHarnessRoutes EVERYTHING_ANSWERS = new StaleHarnessRoutes(_ -> true);
    private static final String STALE = "@airness:registry=http://127.0.0.1:4873/";

    @TempDir
    private Path directory;

    @Test
    @SneakyThrows
    void removesARouteNothingAnswersOnAndKeepsEveryOtherLine() {
        Path npmrc = this.npmrc(
            """
                registry=https://registry.npmjs.org/
                @airness:registry=http://127.0.0.1:4873/
                //registry.npmjs.org/:_authToken=${NPM_TOKEN}
                """
        );
        assertEquals(List.of(STALE), NOTHING_ANSWERS.forget(npmrc));
        assertEquals(
            "registry=https://registry.npmjs.org/\n//registry.npmjs.org/:_authToken=${NPM_TOKEN}\n",
            Files.readString(npmrc)
        );
    }

    @Test
    @SneakyThrows
    void removesTheFileWhenTheStaleRouteWasAllItHeld() {
        Path npmrc = this.npmrc(STALE + "\n\n");
        assertEquals(List.of(STALE), NOTHING_ANSWERS.forget(npmrc));
        assertFalse(Files.exists(npmrc), "a file of nothing but the route goes with it");
    }

    @Test
    @SneakyThrows
    void keepsARouteToARegistryThatServesNow() {
        Path npmrc = this.npmrc(STALE + "\n");
        assertEquals(List.of(), EVERYTHING_ANSWERS.forget(npmrc), "the build's own registry, or a caller's, serves");
        assertEquals(STALE + "\n", Files.readString(npmrc));
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "@airness:registry=http://localhost:4873/", "@airness:registry=http://[::1]:4873/",
            "@airness:registry=http://127.0.0.2:4873/", "@airness:registry=http://LOCALHOST:4873/",
            "@airness:registry = http://127.0.0.1:4873", "@airness:registry=\"http://127.0.0.1:4873/\"",
            "@airness:registry='http://127.0.0.1:4873/'", "  @airness:registry=http://127.0.0.1:4873/  "
        }
    )
    @SneakyThrows
    void readsEverySpellingOfARouteToThisMachine(String route) {
        Path npmrc = this.npmrc(route + "\nsave-exact=true\n");
        assertEquals(List.of(route), NOTHING_ANSWERS.forget(npmrc));
        assertEquals("save-exact=true\n", Files.readString(npmrc));
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "# @airness:registry=http://127.0.0.1:4873/", "; @airness:registry=http://127.0.0.1:4873/",
            "@other:registry=http://127.0.0.1:4873/", "@airness:registry=https://npm.example.com/",
            "@airness:registry=http://npm.example.com:4873/", "@airness:registry=https://127.0.0.1:4873/",
            "@airness:registry=http://127.0.0.1/", "@airness:registry=not an address", "registry=http://127.0.0.1:4873/"
        }
    )
    @SneakyThrows
    void leavesEveryOtherLineAlone(String line) {
        Path npmrc = this.npmrc(line + "\n");
        assertEquals(List.of(), NOTHING_ANSWERS.forget(npmrc));
        assertEquals(line + "\n", Files.readString(npmrc));
    }

    @Test
    void readsNothingWhereThereIsNoFile() {
        assertEquals(List.of(), NOTHING_ANSWERS.forget(this.directory.resolve(".npmrc")));
    }

    @Test
    @SneakyThrows
    void judgesARouteByWhetherItsPortAcceptsAConnection() {
        StaleHarnessRoutes routes = StaleHarnessRoutes.onThisMachine();
        ServerSocket serving = new ServerSocket(0, 1, InetAddress.getByAddress(new byte[] {127, 0, 0, 1}));
        int port = serving.getLocalPort();
        try (serving) {
            Path npmrc = this.npmrc(route(port));
            assertEquals(List.of(), routes.forget(npmrc), "a port that accepts a connection serves");
        }
        Path npmrc = this.npmrc(route(port));
        assertEquals(List.of(route(port).strip()), routes.forget(npmrc), "a closed port refuses the connection");
        assertFalse(Files.exists(npmrc));
    }

    @Test
    void tellsAProjectThatNamesARegistryForTheHarnessPackages() {
        assertTrue(NOTHING_ANSWERS.routed(this.npmrc(" @airness:registry = https://npm.example/")));
        assertTrue(EVERYTHING_ANSWERS.routed(this.npmrc(STALE)));
        assertFalse(NOTHING_ANSWERS.routed(this.npmrc(STALE)), "a registry that no longer runs");
        assertFalse(EVERYTHING_ANSWERS.routed(this.npmrc("# " + STALE + "\nregistry=https://npm.example/")));
        assertFalse(EVERYTHING_ANSWERS.routed(this.directory.resolve("absent")));
    }

    // Three callers fill a queue of one on every system, and connecting without blocking lets each of them wait there.
    @Test
    @SneakyThrows
    void keepsARouteToARegistryTooBusyToAcceptAConnection() {
        try (
            ServerSocket busy = new ServerSocket(0, 1, InetAddress.getByAddress(new byte[] {127, 0, 0, 1}));
            SocketChannel first = SocketChannel.open();
            SocketChannel second = SocketChannel.open();
            SocketChannel third = SocketChannel.open()
        ) {
            queue(first, busy);
            queue(second, busy);
            queue(third, busy);
            Path npmrc = this.npmrc(route(busy.getLocalPort()));
            assertEquals(
                List.of(), StaleHarnessRoutes.onThisMachine().forget(npmrc), "a registry with a full queue runs"
            );
        }
    }

    @SneakyThrows
    private static void queue(SocketChannel caller, ServerSocket server) {
        caller.configureBlocking(false);
        caller.connect(server.getLocalSocketAddress());
    }

    private static String route(int port) {
        return "@airness:registry=http://127.0.0.1:" + port + "/\n";
    }

    @SneakyThrows
    private Path npmrc(String content) {
        return Files.writeString(this.directory.resolve(".npmrc"), content);
    }
}
