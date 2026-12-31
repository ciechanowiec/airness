package eu.ciechanowiec.airness.maven.toolchain;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.PublisherAnswers;
import eu.ciechanowiec.airness.maven.ArchiveServer;
import eu.ciechanowiec.airness.maven.toolchain.manifest.ToolchainManifest;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Each publisher's listing is read the way it names its releases, Temurin and Ubuntu for their long-term-support
 * lines alone, and a listing that cannot be read fails.
 */
class ReleaseSourcesTest {

    private static final String JDK = "jdk";
    private static final String PINNED = "25.0.5.1+2";
    private static final String LATEST
        = "<a href=\"/adoptium/temurin25-binaries/releases/tag/jdk-25.0.6.1+7\">";

    private static final Map<String, String> PATHS = Map.of(
        JDK, temurin(25), "maven", "/central/org/apache/maven/apache-maven/maven-metadata.xml",
        "docker", "/docker/linux/static/stable/x86_64/", "compose", "/github/docker/compose/releases.atom",
        "opentofu", "/github/opentofu/opentofu/releases.atom", "jq", "/github/jqlang/jq/releases.atom", "node",
        "/nodejs/index.json",
        "pnpm", "/npm/@pnpm/exe", "ubuntu", "/ubuntu/ubuntu-base/releases/"
    );

    private final ArchiveServer server;
    private final ReleaseSources sources;

    ReleaseSourcesTest() {
        this.server = new ArchiveServer();
        this.sources = new ReleaseSources(
            Map.of(
                "central", this.address("/central/"), "docker", this.address("/docker/"),
                "github", this.address("/github/"),
                "nodejs", this.address("/nodejs/"), "npm", this.address("/npm/"), "ubuntu", this.address("/ubuntu/")
            ), PublisherAnswers.inHome()
        );
    }

    @AfterEach
    void stop() {
        this.server.close();
    }

    @Test
    void readsTheNewestBuildOfThePinnedTemurinFeatureAndOfTheTwoLongTermSupportOnesAfterIt() {
        this.serve(temurin(25), LATEST);
        assertEquals(List.of("25.0.6.1+7"), this.sources.releases(JDK, PINNED), "no later one is published");
        this.serve(temurin(26), "<a href=\"/adoptium/temurin26-binaries/releases/tag/jdk-26.0.2+1\">");
        this.serve(temurin(29), "<a href=\"/adoptium/temurin29-binaries/releases/tag/jdk-29%2B36\">");
        this.serve(temurin(33), "<a href=\"/adoptium/temurin33-binaries/releases/tag/jdk-33.0.1+3\">");
        assertEquals(
            List.of("25.0.6.1+7", "29+36", "33.0.1+3"), this.sources.releases(JDK, PINNED),
            "a feature between two long-term-support ones is not read"
        );
    }

    @Test
    void passesOverALaterTemurinFeatureThatPublishesPreviewsAlone() {
        this.serve(temurin(25), LATEST);
        this.serve(
            temurin(29),
            "<a href=\"/adoptium/temurin29-binaries/releases/tag/jdk-29%2B9-ea-beta\">"
                + " <a href=\"/adoptium/temurin29-binaries/releases/tag/jdk-29+10-ea-beta\">"
        );
        this.serve(temurin(33), "There aren't any releases here");
        assertEquals(List.of("25.0.6.1+7"), this.sources.releases(JDK, PINNED));
    }

    @Test
    void neverKeepsAPageThatNamesNoReleaseInPlaceOfTheLastAnswer(@TempDir Path home) {
        Map<String, String> listings = Map.of(
            JDK, LATEST, "maven", "<version>3.10.3</version>", "docker", "docker-29.11.0.tgz",
            "compose", "/releases/tag/v5.8.1\"", "opentofu", "/releases/tag/v1.13.12\"",
            "jq", "/releases/tag/jq-1.8.2\"",
            "node", "[{\"version\": \"v26.13.1\", \"lts\": \"Name\"}]", "pnpm", "{\"versions\": {\"12.23.0\": {}}}",
            "ubuntu", "href=\"26.04.1/\""
        );
        PATHS.forEach(
            (tool, path) -> {
                ReleaseSources kept = new ReleaseSources(this.sources.addresses(), PublisherAnswers.in(home));
                this.serve(path, Optional.ofNullable(listings.get(tool)).orElseThrow());
                List<String> named = kept.releases(tool, PINNED);
                this.serve(path, "<html><body>Unavailable</body></html>");
                assertEquals(named, kept.releases(tool, PINNED), tool);
                assertEquals(named, kept.releases(tool, PINNED), "the page was not kept for " + tool);
            }
        );
    }

    @Test
    void tellsAnOutageOfGithubFromAFeatureWithoutARelease(@TempDir Path home) {
        ReleaseSources kept = new ReleaseSources(
            Map.of("github", this.address("/github/")), PublisherAnswers.in(home)
        );
        this.server.refuse(temurin(25), 403);
        assertThrows(IllegalStateException.class, () -> kept.releases(JDK, PINNED), "nothing is known yet");
        this.serve(temurin(25), LATEST);
        assertEquals(List.of("25.0.6.1+7"), kept.releases(JDK, PINNED), "29 and 33 have no release");
        this.server.refuse(temurin(29), 403);
        this.server.refuse(temurin(33), 403);
        assertEquals(List.of("25.0.6.1+7"), kept.releases(JDK, PINNED), "and had none when GitHub went down");
        assertEquals(2, kept.answers().standIns().size());
    }

    @Test
    void failsOnATemurinFeatureThatCannotBeReadOrNamesNoBuild() {
        assertThrows(
            IllegalStateException.class, () -> this.sources.releases(JDK, PINNED), "the pinned one is missing"
        );
        this.serve(temurin(25), "<a href=\"/adoptium/temurin25-binaries/releases/tag/jdk-25.0.6+7\">");
        this.server.refuse(temurin(29), 403);
        assertThrows(
            IllegalStateException.class, () -> this.sources.releases(JDK, PINNED), "a later one is refused"
        );
        this.serve(temurin(25), "<a href=\"/adoptium/temurin25-binaries/releases/tag/jdk-25%2B36-ea-beta\">");
        assertThrows(
            IllegalStateException.class, () -> this.sources.releases(JDK, PINNED), "a preview is no build"
        );
    }

    @Test
    void readsMavenDockerComposeBuildxOpenTofuJqAndTheNucleiTemplatesFromTheirListings() {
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
        this.serve(
            "/github/jqlang/jq/releases.atom",
            "<link href=\"https://x/releases/tag/jq-1.8.3rc1\"/><link href=\"https://x/releases/tag/jq-1.8.2\"/>"
        );
        this.serve(
            "/github/projectdiscovery/nuclei-templates/releases.atom", "<link href=\"https://x/releases/tag/v10.5.5\"/>"
        );
        assertAll(
            () -> assertEquals(List.of("10.5.5"), this.sources.releases("nuclei-templates", "10.5.4")),
            () -> assertEquals(List.of("1.13.12"), this.sources.releases("opentofu", "1.13.11")),
            () -> assertEquals(List.of("1.8.2"), this.sources.releases("jq", "1.8.1")),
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
        this.serve("/nodejs/index.json", "not json");
        assertAll(
            () -> assertTrue(String.valueOf(missing.getMessage()).endsWith("answered with HTTP 404")),
            () -> assertThrows(IllegalStateException.class, () -> this.sources.releases("node", "26.13.1")),
            () -> assertThrows(IllegalStateException.class, () -> this.sources.releases("kit", "1.0.0")),
            () -> assertThrows(
                IllegalStateException.class,
                () -> new ReleaseSources(Map.of(), PublisherAnswers.inHome()).releases("docker", "29.10.2")
            )
        );
    }

    @Test
    void knowsAListingOfEveryToolTheShippedManifestPins() {
        ToolchainManifest manifest = ToolchainManifest.shipped();
        ReleaseSources nowhere = new ReleaseSources(Map.of(), PublisherAnswers.inHome());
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

    private static String temurin(int feature) {
        return "/github/adoptium/temurin" + feature + "-binaries/releases/latest";
    }
}
