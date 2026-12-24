package eu.ciechanowiec.airness.maven.toolchain;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.maven.ArchiveServer;
import eu.ciechanowiec.airness.maven.toolchain.manifest.ToolchainManifest;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * Each publisher's listing is read the way it names its releases, Temurin and Ubuntu for their long-term-support
 * lines alone, and a listing that cannot be read fails.
 */
class ReleaseSourcesTest {

    private final ArchiveServer server;
    private final ReleaseSources sources;

    ReleaseSourcesTest() {
        this.server = new ArchiveServer();
        this.sources = new ReleaseSources(
            Map.of(
                "adoptium", this.address("/adoptium/"), "central", this.address("/central/"),
                "docker", this.address("/docker/"), "github", this.address("/github/"),
                "nodejs", this.address("/nodejs/"), "npm", this.address("/npm/"), "ubuntu", this.address("/ubuntu/")
            )
        );
    }

    @AfterEach
    void stop() {
        this.server.close();
    }

    @Test
    void readsTheNewestBuildOfEveryLongTermSupportFeatureOfTemurinFromThePinnedOneOn() {
        this.serve("/adoptium/info/available_releases", "{\"available_lts_releases\": [21, 25, 29]}");
        this.serve("/adoptium/assets/latest/25/hotspot", build("25.0.6+7-LTS"));
        this.serve("/adoptium/assets/latest/29/hotspot", build("29.0.1+3-LTS"));
        assertEquals(List.of("25.0.6+7", "29.0.1+3"), this.sources.releases("jdk", "25.0.5.1+2"));
    }

    @Test
    void readsMavenDockerComposeBuildxAndOpenTofuFromTheirListings() {
        this.serve(
            "/central/org/apache/maven/apache-maven/maven-metadata.xml",
            "<versions><version>3.10.2</version><version>3.10.3</version><version>4.0.0-rc-7</version></versions>"
        );
        this.serve(
            "/docker/linux/static/stable/x86_64/",
            "<a href=\"docker-29.10.2.tgz\">docker-29.10.2.tgz</a> <a href=\"docker-29.11.0.tgz\">x</a>"
        );
        this.serve(
            "/github/docker/compose/releases.atom",
            "<link href=\"https://github.com/docker/compose/releases/tag/v5.8.1\"/>"
                + " &lt;a href=&quot;https://github.com/docker/compose/releases/tag/v5.7.0&quot;&gt;"
        );
        this.serve("/github/docker/buildx/releases.atom", "<link href=\"https://x/releases/tag/v0.40.0\"/>");
        this.serve(
            "/github/opentofu/opentofu/releases.atom",
            "<link href=\"https://x/releases/tag/v1.14.0-beta1\"/><link href=\"https://x/releases/tag/v1.13.12\"/>"
        );
        assertAll(
            () -> assertEquals(List.of("1.13.12"), this.sources.releases("opentofu", "1.13.11")),
            () -> assertEquals(List.of("3.10.2", "3.10.3", "4.0.0-rc-7"), this.sources.releases("maven", "3.10.2")),
            () -> assertEquals(List.of("29.10.2", "29.11.0"), this.sources.releases("docker", "29.10.2")),
            () -> assertEquals(List.of("5.8.1"), this.sources.releases("compose", "5.8.1")),
            () -> assertEquals(List.of("0.40.0"), this.sources.releases("buildx", "0.39.1"))
        );
    }

    @Test
    void readsTheLongTermSupportReleasesOfNodeAloneAndEveryReleaseOfPnpm() {
        this.serve(
            "/nodejs/index.json",
            "[{\"version\": \"v27.0.0\", \"lts\": false}, {\"version\": \"v26.13.1\", \"lts\": \"Name\"},"
                + " {\"version\": \"v24.12.0\", \"lts\": \"Other\"}]"
        );
        this.serve("/npm/@pnpm/exe", "{\"versions\": {\"12.23.0\": {}, \"13.0.0-rc.1\": {}, \"13.1.0\": {}}}");
        assertAll(
            () -> assertEquals(List.of("26.13.1", "24.12.0"), this.sources.releases("node", "26.13.1")),
            () -> assertEquals(List.of("12.23.0", "13.0.0-rc.1", "13.1.0"), this.sources.releases("pnpm", "12.23.0"))
        );
    }

    @Test
    void readsTheLongTermSupportReleasesOfUbuntuBaseAlone() {
        this.serve(
            "/ubuntu/ubuntu-base/releases/",
            "<a href=\"25.04/\"> <a href=\"25.10/\"> <a href=\"26.04/\"> <a href=\"26.04.1/\"> <a href=\"26.04.1/\">"
                + " <a href=\"27.04/\"> <a href=\"28.04/\">"
        );
        assertEquals(List.of("26.04", "26.04.1", "28.04"), this.sources.releases("ubuntu", "26.04.1"));
    }

    @Test
    void failsOnAListingThatCannotBeReadOrATheToolItKnowsNoListingOf() {
        IllegalStateException missing = assertThrows(
            IllegalStateException.class, () -> this.sources.releases("maven", "3.10.2")
        );
        this.serve("/adoptium/info/available_releases", "not json");
        assertAll(
            () -> assertTrue(String.valueOf(missing.getMessage()).endsWith("answered with HTTP 404")),
            () -> assertThrows(IllegalStateException.class, () -> this.sources.releases("jdk", "25.0.5.1+2")),
            () -> assertThrows(IllegalStateException.class, () -> this.sources.releases("kit", "1.0.0")),
            () -> assertThrows(
                IllegalStateException.class,
                () -> new ReleaseSources(Map.of()).releases("docker", "29.10.2")
            )
        );
    }

    @Test
    void knowsAListingOfEveryToolTheShippedManifestPins() {
        ToolchainManifest manifest = ToolchainManifest.shipped();
        ReleaseSources nowhere = new ReleaseSources(Map.of());
        manifest.tools().stream().filter(tool -> manifest.revision(tool).isEmpty()).forEach(
            tool -> {
                IllegalStateException refused = assertThrows(
                    IllegalStateException.class, () -> nowhere.releases(tool, manifest.version(tool))
                );
                assertTrue(String.valueOf(refused.getMessage()).startsWith("No address names"), tool);
            }
        );
    }

    private void serve(String path, String body) {
        this.server.serve(path, body.getBytes(UTF_8));
    }

    private String address(String path) {
        return this.server.uri(path).toString();
    }

    private static String build(String version) {
        return "[{\"version\": {\"openjdk_version\": \"" + version + "\"}}]";
    }
}
