package eu.ciechanowiec.airness.maven.toolchain;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import eu.ciechanowiec.airness.governance.TransientRetry;
import eu.ciechanowiec.airness.governance.dependency.CentralAnswers;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.IntStream;

/**
 * Where the publisher of each pinned tool lists its releases, and how its listing names them.
 *
 * <p>Temurin is listed by the Adoptium API, which names its long-term-support features and the newest build of
 * each, and only those are read, so a feature release that Adoptium supports for six months is never offered. Maven
 * is listed by its Maven Central metadata, Docker Engine by the directory of its static archives, Docker Compose,
 * Docker Buildx and OpenTofu by the release feeds of their GitHub repositories, which no anonymous rate limit
 * throttles, Node by its release index, where only a long-term-support release is read, pnpm by the npm registry's
 * listing of its native executable, and Ubuntu Base by the directory of its releases, where only a long-term-support
 * release, an April release of an even year, is read. A browser is listed by the Playwright of the harness, which
 * drives the release of it that its driver names, so it moves when Playwright does. A listing that cannot be read
 * fails rather than passes, as the rest of version checking does.
 *
 * @param addresses the address of each publisher's listing, under the names {@code adoptium}, {@code central},
 *                  {@code docker}, {@code github}, {@code nodejs}, {@code npm} and {@code ubuntu}
 */
public record ReleaseSources(Map<String, String> addresses) {

    private static final String ADOPTIUM = "adoptium";
    private static final Map<String, String> PUBLISHED = Map.of(
        ADOPTIUM, "https://api.adoptium.net/v3/",
        "central", "https://repo1.maven.org/maven2/",
        "docker", "https://download.docker.com/",
        "github", "https://github.com/",
        "nodejs", "https://nodejs.org/dist/",
        "npm", "https://registry.npmjs.org/",
        "ubuntu", "https://cdimage.ubuntu.com/"
    );
    private static final Duration TIMEOUT = Duration.ofSeconds(30);
    private static final int OK = 200;
    private static final Pattern MAVEN = Pattern.compile("<version>([^<]+)</version>");
    private static final Pattern DOCKER = Pattern.compile("docker-(\\d+(?:\\.\\d+)+)\\.tgz");
    private static final Pattern TAG = Pattern.compile("/releases/tag/v?(\\d+(?:\\.\\d+)+)\"");
    private static final Pattern UBUNTU = Pattern.compile("href=\"(\\d\\d)\\.04((?:\\.\\d+)?)/\"");
    private static final String LTS = "-LTS";

    /**
     * Copies the addresses, so the sources cannot change after they were named.
     *
     * @param addresses the address of each publisher's listing
     */
    public ReleaseSources {
        addresses = Map.copyOf(addresses);
    }

    /**
     * The listings the publishers keep.
     *
     * @return the sources
     */
    public static ReleaseSources published() {
        return new ReleaseSources(PUBLISHED);
    }

    /**
     * Every release of a tool its publisher lists that the freshness bound may offer.
     *
     * @param tool   the tool, as the toolchain manifest names it
     * @param pinned the release the manifest pins, whose line the listing starts from
     * @return the releases
     * @throws IllegalStateException when the listing cannot be read, or Airness knows no listing of the tool
     */
    public List<String> releases(String tool, String pinned) {
        return switch (tool) {
            case "jdk" -> this.temurin(Integer.parseInt(pinned.substring(0, pinned.indexOf('.'))));
            case "maven" -> matches(MAVEN, this.read("central", "org/apache/maven/apache-maven/maven-metadata.xml"));
            case "docker" -> matches(DOCKER, this.read("docker", "linux/static/stable/x86_64/"));
            case "compose", "buildx" -> matches(TAG, this.read("github", "docker/" + tool + "/releases.atom"));
            case "opentofu" -> matches(TAG, this.read("github", "opentofu/opentofu/releases.atom"));
            case "node" -> json(this.read("nodejs", "index.json")).valueStream()
                .filter(release -> release.path("lts").isTextual())
                .map(release -> release.path("version").asText())
                .map(release -> release.startsWith("v") ? release.substring(1) : release)
                .toList();
            case "pnpm" -> json(this.read("npm", "@pnpm%2fexe")).path("versions").propertyStream()
                .map(Map.Entry::getKey)
                .toList();
            case "chromium", "chromium-headless-shell" -> List.of(
                PlaywrightBrowser.named(tool).map(PlaywrightBrowser::version).orElseThrow(
                    () -> new IllegalStateException("The Playwright of the harness drives no " + tool)
                )
            );
            case "ubuntu" -> UBUNTU.matcher(this.read("ubuntu", "ubuntu-base/releases/")).results()
                .filter(release -> Integer.parseInt(release.group(1)) % 2 == 0)
                .map(release -> release.group(1) + ".04" + release.group(2))
                .distinct()
                .toList();
            default -> throw new IllegalStateException("Airness knows no listing of the releases of " + tool);
        };
    }

    // The newest build of every long-term-support feature from the pinned one on.
    private List<String> temurin(int feature) {
        JsonNode available = json(this.read(ADOPTIUM, "info/available_releases"));
        return available.path("available_lts_releases").valueStream()
            .map(JsonNode::asInt)
            .filter(lts -> lts >= feature)
            .map(this::latestBuilds)
            .flatMap(builds -> IntStream.range(0, builds.size()).mapToObj(builds::get))
            .map(build -> build.path("version").path("openjdk_version").asText())
            .map(build -> build.endsWith(LTS) ? build.substring(0, build.length() - LTS.length()) : build)
            .distinct()
            .toList();
    }

    // The newest build of one long-term-support feature, as Adoptium lists it for each platform alike.
    private JsonNode latestBuilds(int feature) {
        return json(
            this.read(
                ADOPTIUM, "assets/latest/" + feature + "/hotspot?image_type=jdk&os=linux&architecture=x64"
                    + "&vendor=eclipse"
            )
        );
    }

    private static List<String> matches(Pattern pattern, String listing) {
        return pattern.matcher(listing).results().map(match -> match.group(1)).distinct().toList();
    }

    private String read(String publisher, String path) {
        String address = Optional.ofNullable(this.addresses.get(publisher)).orElseThrow(
            () -> new IllegalStateException("No address names the listing of " + publisher)
        ) + path;
        // Maven Central's listing is kept for the day, as the dependencies' listings are, and no other is.
        return CentralAnswers.inHome().answer(address, () -> fetch(address));
    }

    private static String fetch(String address) {
        HttpRequest request = HttpRequest.newBuilder(URI.create(address)).timeout(TIMEOUT).GET().build();
        try (HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).build()) {
            HttpResponse<String> response = TransientRetry.REGISTRIES.send(client, request);
            if (response.statusCode() != OK) {
                throw new IllegalStateException(address + " answered with HTTP " + response.statusCode());
            }
            return response.body();
        } catch (IOException exception) {
            throw new IllegalStateException(address + " could not be read: " + exception.getMessage(), exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while reading " + address, exception);
        }
    }

    private static JsonNode json(String text) {
        try {
            return new ObjectMapper().readTree(text);
        } catch (JsonMappingException exception) {
            throw new IllegalStateException(
                "A release listing is JSON no tree holds: " + exception.getMessage(), exception
            );
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("A release listing is no JSON: " + exception.getMessage(), exception);
        }
    }
}
