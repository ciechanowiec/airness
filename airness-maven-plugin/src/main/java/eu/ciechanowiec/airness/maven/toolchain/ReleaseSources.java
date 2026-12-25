package eu.ciechanowiec.airness.maven.toolchain;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import eu.ciechanowiec.airness.governance.PublisherAnswers;
import eu.ciechanowiec.airness.governance.TransientRetry;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * Where the publisher of each pinned tool lists its releases, and how its listing names them.
 *
 * <p>Temurin is listed by the GitHub repository each feature is published in and downloaded from, whose latest
 * release is its newest build. Only long-term-support features are read, every fourth one, so a feature release
 * that Adoptium supports for six months is never offered. Maven is listed by its Maven Central metadata, Docker
 * Engine by the directory of its static archives, Docker Compose, Docker Buildx and OpenTofu by the release feeds
 * of their GitHub repositories, which no anonymous rate limit throttles, Node by its release index, where only a
 * long-term-support release is read, pnpm by the npm registry's listing of its native executable, and Ubuntu Base
 * by the directory of its releases, where only a long-term-support release, an April release of an even year, is
 * read. A browser is listed by the Playwright of the harness, which drives the release of it that its driver names,
 * so it moves when Playwright does. A listing that cannot be read, and for which no recent answer stands in, fails
 * rather than passes, as the rest of version checking does.
 *
 * @param addresses the address of each publisher's listing, under the names {@code central}, {@code docker},
 *                  {@code github}, {@code nodejs}, {@code npm} and {@code ubuntu}
 * @param answers   the last answers, which stand in for a publisher that cannot be read
 */
public record ReleaseSources(Map<String, String> addresses, PublisherAnswers answers) {

    private static final String GITHUB = "github";
    private static final Map<String, String> PUBLISHED = Map.of(
        "central", "https://repo1.maven.org/maven2/",
        "docker", "https://download.docker.com/",
        GITHUB, "https://github.com/",
        "nodejs", "https://nodejs.org/dist/",
        "npm", "https://registry.npmjs.org/",
        "ubuntu", "https://cdimage.ubuntu.com/"
    );
    private static final Duration TIMEOUT = Duration.ofSeconds(30);
    private static final int OK = 200;
    private static final int NOT_FOUND = 404;
    private static final int LTS_STEP = 4;
    // Kept for a feature without a release, so an outage of GitHub is told apart from it.
    private static final String UNPUBLISHED = "";
    private static final Pattern MAVEN = Pattern.compile("<version>([^<]+)</version>");
    private static final Pattern DOCKER = Pattern.compile("docker-(\\d+(?:\\.\\d+)+)\\.tgz");
    private static final Pattern TAG = Pattern.compile("/releases/tag/v?(\\d+(?:\\.\\d+)+)\"");
    private static final Pattern UBUNTU = Pattern.compile("href=\"(\\d\\d)\\.04((?:\\.\\d+)?)/\"");
    private static final Pattern TEMURIN = Pattern.compile(
        "/releases/tag/jdk-(\\d+(?:\\.\\d+)*)(?:\\+|%2B)(\\d+)(?![\\d-])"
    );

    /**
     * Copies the addresses, so the sources cannot change after they were named.
     *
     * @param addresses the address of each publisher's listing
     * @param answers   the last answers
     */
    public ReleaseSources {
        addresses = Map.copyOf(addresses);
    }

    /**
     * The listings the publishers keep.
     *
     * @param answers the last answers, which stand in for a publisher that cannot be read
     * @return the sources
     */
    public static ReleaseSources published(PublisherAnswers answers) {
        return new ReleaseSources(PUBLISHED, answers);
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
            case "maven" -> this.read(
                "central", "org/apache/maven/apache-maven/maven-metadata.xml", listing -> matches(MAVEN, listing)
            );
            case "docker" -> this.read(
                "docker", "linux/static/stable/x86_64/", listing -> matches(DOCKER, listing)
            );
            case "compose", "buildx" -> this.read(
                GITHUB, "docker/" + tool + "/releases.atom", listing -> matches(TAG, listing)
            );
            case "opentofu" -> this.read(
                GITHUB, "opentofu/opentofu/releases.atom", listing -> matches(TAG, listing)
            );
            case "node" -> this.read("nodejs", "index.json", ReleaseSources::node);
            case "pnpm" -> this.read(
                "npm", "@pnpm%2fexe",
                listing -> json(listing).path("versions").propertyStream().map(Map.Entry::getKey).toList()
            );
            case "chromium", "chromium-headless-shell" -> List.of(
                PlaywrightBrowser.named(tool).map(PlaywrightBrowser::version).orElseThrow(
                    () -> new IllegalStateException("The Playwright of the harness drives no " + tool)
                )
            );
            case "ubuntu" -> this.read("ubuntu", "ubuntu-base/releases/", ReleaseSources::ubuntu);
            default -> throw new IllegalStateException("Airness knows no listing of the releases of " + tool);
        };
    }

    // The newest build of the pinned long-term-support feature and of the two after it, which is as far as the
    // freshness bound looks. A feature without a release yet is no failure for a later feature and is one for the
    // pinned feature: GitHub answers with HTTP 404 before its repository exists, and then with a list of previews.
    private List<String> temurin(int feature) {
        List<String> pinned = this.read(GITHUB, temurinRelease(feature), ReleaseSources::temurinBuild);
        Stream<String> later = IntStream.of(feature + LTS_STEP, feature + 2 * LTS_STEP)
            .mapToObj(next -> this.address(GITHUB, temurinRelease(next)))
            .map(address -> this.answers.answer(address, () -> fetched(address).orElse(UNPUBLISHED)))
            .flatMap(page -> temurinBuild(page).stream());
        return Stream.concat(pinned.stream(), later).toList();
    }

    private static String temurinRelease(int feature) {
        return "adoptium/temurin" + feature + "-binaries/releases/latest";
    }

    // The build a page of the latest release names first, none when the page lists previews alone.
    private static List<String> temurinBuild(String page) {
        return TEMURIN.matcher(page).results().limit(1).map(tag -> tag.group(1) + '+' + tag.group(2)).toList();
    }

    private static List<String> node(String listing) {
        return json(listing).valueStream()
            .filter(release -> release.path("lts").isTextual())
            .map(release -> release.path("version").asText())
            .map(release -> release.startsWith("v") ? release.substring(1) : release)
            .toList();
    }

    private static List<String> ubuntu(String listing) {
        return UBUNTU.matcher(listing).results()
            .filter(release -> Integer.parseInt(release.group(1)) % 2 == 0)
            .map(release -> release.group(1) + ".04" + release.group(2))
            .distinct()
            .toList();
    }

    private static List<String> matches(Pattern pattern, String listing) {
        return pattern.matcher(listing).results().map(match -> match.group(1)).distinct().toList();
    }

    // The releases a listing names, read from it by the given function.
    private List<String> read(String publisher, String path, Function<String, List<String>> releases) {
        String address = this.address(publisher, path);
        return releases.apply(this.answers.answer(address, () -> listing(address, releases)));
    }

    // A page that names no release, as an error page does, is a failure, so it never replaces the last answer.
    private static String listing(String address, Function<String, List<String>> releases) {
        String page = fetched(address).orElseThrow(
            () -> new IllegalStateException(address + " answered with HTTP " + NOT_FOUND)
        );
        if (releases.apply(page).isEmpty()) {
            throw new IllegalStateException(address + " names no release");
        }
        return page;
    }

    private String address(String publisher, String path) {
        return Optional.ofNullable(this.addresses.get(publisher)).orElseThrow(
            () -> new IllegalStateException("No address names the listing of " + publisher)
        ) + path;
    }

    // What an address answers with, empty when it answers that nothing is there.
    private static Optional<String> fetched(String address) {
        HttpResponse<String> response = sent(address);
        return switch (response.statusCode()) {
            case OK -> Optional.of(response.body());
            case NOT_FOUND -> Optional.empty();
            default -> throw new IllegalStateException(address + " answered with HTTP " + response.statusCode());
        };
    }

    private static HttpResponse<String> sent(String address) {
        HttpRequest request = HttpRequest.newBuilder(URI.create(address)).timeout(TIMEOUT).GET().build();
        try (HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).build()) {
            return TransientRetry.REGISTRIES.send(client, request);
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
