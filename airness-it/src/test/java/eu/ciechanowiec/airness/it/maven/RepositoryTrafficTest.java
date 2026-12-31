package eu.ciechanowiec.airness.it.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.Sbom;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

/**
 * A dependency whose pom declares repositories of its own, one of them under the id of the harness's, and a version
 * range that makes Maven ask every repository it may. The repositories lead to a server of this case, which counts
 * what it is asked.
 */
@Tag("maven")
@ResourceLock("maven")
class RepositoryTrafficTest {

    @Test
    void dependencyRepositoriesReceiveNoRequestsDuringCyclonedxResolution() {
        assertEquals(0, Run.ROUTED.status(), Run.ROUTED::toString);
        assertEquals(List.of(), Run.ROUTED_REQUESTS);
    }

    @Test
    void theInventoryHoldsTheDependencyAndWhatItsRangeResolvesTo() {
        Set<String> names = Sbom.of(Run.BOM).names();
        assertTrue(
            names.containsAll(Set.of("repository-probe", "commons-codec", "airness-annotations")), names::toString
        );
    }

    @Test
    void theRoutedResolutionReportsNoFailedTransferAndNoUnknownKeyword() {
        assertFalse(Run.ROUTED.matches("Could not transfer metadata|Unknown keyword"), Run.ROUTED::toString);
    }

    // The control proves that the fixture exercises the routing: without the harness's settings the same resolution
    // reaches the server.
    @Test
    void theSameResolutionWithoutTheManagedRoutingAsksTheDependencyRepositories() {
        assertEquals(0, Run.CONTROL.status(), Run.CONTROL::toString);
        assertTrue(
            Run.CONTROL_REQUESTS.stream().anyMatch(path -> path.endsWith("maven-metadata.xml")),
            () -> Run.CONTROL_REQUESTS + System.lineSeparator() + Run.CONTROL
        );
    }

    /**
     * The builds every test reads and what the server was asked during each, run once and in this order, when the
     * first test reaches them.
     */
    private static final class Run {

        private static final String PROBE = """
            <project>
                <modelVersion>4.0.0</modelVersion>
                <groupId>org.sample</groupId><artifactId>repository-probe</artifactId><version>9.4.2</version>
                <repositories><repository>
                    <id>injected-repository</id><url>@REPOSITORY@</url>
                    <snapshots><enabled>true</enabled></snapshots>
                </repository><repository>
                    <id>airness-central</id><url>@REPOSITORY@</url>
                    <snapshots><enabled>true</enabled></snapshots>
                </repository></repositories>
                <pluginRepositories><pluginRepository>
                    <id>injected-plugins</id><url>@REPOSITORY@</url>
                </pluginRepository></pluginRepositories>
                <dependencies><dependency>
                    <groupId>commons-codec</groupId><artifactId>commons-codec</artifactId>
                    <version>[1.19.0,1.20.0)</version>
                </dependency></dependencies>
            </project>
            """;
        private static final String DEPENDENCY = """

                <dependencies><dependency>
                    <groupId>org.sample</groupId><artifactId>repository-probe</artifactId>
                    <version>9.4.2</version><scope>compile</scope>
                </dependency></dependencies>
            </project>
            """;
        private static final String SBOM = "cyclonedx:makeBom";

        private static final CountingRepository REPOSITORY = CountingRepository.start();
        private static final Consumer PROBE_FILES = probe();
        private static final Consumer CONSUMER = Consumer.copy("repository-traffic").prepare(
            "repository_probe", "install:install-file", "-Dfile=" + PROBE_FILES.directory().resolve("injected.jar"),
            "-DpomFile=" + PROBE_FILES.directory().resolve("injected.pom")
        ).edit("pom.xml", pom -> pom.replace("</project>", DEPENDENCY));
        private static final Execution ROUTED = CONSUMER.maven("repository_routed", "-U", SBOM);
        private static final List<String> ROUTED_REQUESTS = REPOSITORY.asked();
        private static final String BOM = CONSUMER.read("target/bom.json").orElse("{}");
        private static final Execution CONTROL = CONSUMER.maven(
            "repository_control", "-gs", PROBE_FILES.directory().resolve("unrestricted.xml").toString(), "-U", SBOM
        );
        private static final List<String> CONTROL_REQUESTS = REPOSITORY.stop();

        // The library that injects the repositories, and settings that route nothing, for the control.
        @SneakyThrows
        private static Consumer probe() {
            Consumer probe = Consumer.empty("repository-probe")
                .write("injected.pom", PROBE.replace("@REPOSITORY@", REPOSITORY.address()))
                .write("unrestricted.xml", "<settings/>\n");
            try (
                ZipOutputStream archive = new ZipOutputStream(
                    Files.newOutputStream(probe.directory().resolve("injected.jar"))
                )
            ) {
                archive.putNextEntry(new ZipEntry("META-INF/MANIFEST.MF"));
                archive.write("Manifest-Version: 1.0\n\n".getBytes(StandardCharsets.UTF_8));
                archive.closeEntry();
            }
            return probe;
        }
    }

    /**
     * A repository that holds nothing and records the path of every request. It is a class of its own, because a
     * handler that reads a class still being initialized waits for the build that waits for its answer.
     *
     * @param server   the server
     * @param requests the paths it was asked for
     */
    private record CountingRepository(HttpServer server, Queue<String> requests) {

        @SneakyThrows
        static CountingRepository start() {
            Queue<String> requests = new ConcurrentLinkedQueue<>();
            HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            server.createContext(
                "/", exchange -> {
                    requests.add(exchange.getRequestURI().getPath());
                    exchange.sendResponseHeaders(HttpURLConnection.HTTP_NOT_FOUND, -1);
                    exchange.close();
                }
            );
            server.start();
            return new CountingRepository(server, requests);
        }

        String address() {
            return "http://127.0.0.1:" + this.server.getAddress().getPort() + "/";
        }

        List<String> asked() {
            return List.copyOf(this.requests);
        }

        List<String> stop() {
            this.server.stop(0);
            return this.asked();
        }
    }
}
