package eu.ciechanowiec.airness.governance.action;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.sun.net.httpserver.HttpServer;
import eu.ciechanowiec.airness.governance.PublisherAnswers;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import lombok.SneakyThrows;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The commits of releases are read from the listing of references, their dates from the feed of releases or else from
 * the feed of the commits at the tag, and a page of another kind fails rather than reads as no release.
 */
class GitHubReleasesTest {

    private static final String SLUG = "octo/cache";
    private static final String FEED = "/octo/cache/releases.atom";
    private static final String SECOND_PAGE = FEED + "?after=v6.1.0";
    private static final String REFERENCES = "/octo/cache/info/refs?service=git-upload-pack";
    private static final String COMMIT_FEED = "/octo/cache/commits/setup/v1.0.0.atom";
    private static final String TAG_OBJECT = "a".repeat(40);
    private static final String COMMIT = "b".repeat(40);
    private static final String OLDER = "c".repeat(40);
    private static final String RELEASES = """
        <?xml version="1.0" encoding="UTF-8"?>
        <feed xmlns="http://www.w3.org/2005/Atom">
          <id>tag:github.com,2008:https://github.com/octo/cache/releases</id>
          <updated>2030-01-01T00:00:00Z</updated>
          <entry>
            <id>tag:github.com,2008:Repository/215566462/v6.1.0</id>
            <updated>2026-06-26T19:17:06Z</updated>
          </entry>
        </feed>
        """;
    private static final String LISTING = "001e# service=git-upload-pack\n00000155" + COMMIT
        + " HEAD\0multi_ack symref=HEAD:refs/heads/main\n"
        + "003f" + OLDER + " refs/heads/main\n"
        + "003f" + OLDER + " refs/pull/6/head\n"
        + "003f" + OLDER + " refs/tags/setup/v1.0.0+1\n"
        + "003f" + OLDER + " refs/tags/setup/v1.0.0\n"
        + "003f" + TAG_OBJECT + " refs/tags/v6.1.0\n"
        + "0042" + COMMIT + " refs/tags/v6.1.0^{}\n0000";
    private static final String COMMITS = """
        <feed xmlns="http://www.w3.org/2005/Atom">
          <updated>2030-01-01T00:00:00Z</updated>
          <entry>
            <id>tag:github.com,2008:Grit::Commit/cccc</id>
            <updated>2025-12-11T21:15:52Z</updated>
          </entry>
          <entry>
            <updated>2020-01-01T00:00:00Z</updated>
          </entry>
        </feed>
        """;

    private final HttpServer server;
    private final Map<String, String> pages;
    private final Queue<String> asked;

    @TempDir
    private Path directory;

    @SneakyThrows
    GitHubReleasesTest() {
        this.pages = new ConcurrentHashMap<>(
            Map.of(FEED, RELEASES, REFERENCES, LISTING, COMMIT_FEED, COMMITS)
        );
        this.pages.put(SECOND_PAGE, "<feed></feed>");
        this.asked = new ConcurrentLinkedQueue<>();
        this.server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        this.server.createContext(
            "/", exchange -> {
                String address = exchange.getRequestURI().toString();
                this.asked.add(address);
                Optional<byte[]> page = Optional.ofNullable(this.pages.get(address))
                    .map(text -> text.getBytes(StandardCharsets.UTF_8));
                exchange.sendResponseHeaders(page.isPresent() ? 200 : 404, page.map(body -> body.length).orElse(-1));
                try (exchange) {
                    exchange.getResponseBody().write(page.orElseGet(() -> new byte[0]));
                }
            }
        );
        this.server.start();
    }

    @AfterEach
    void stop() {
        this.server.stop(0);
    }

    private GitHubReleases source() {
        return new GitHubReleases(
            "http://127.0.0.1:" + this.server.getAddress().getPort() + "/",
            PublisherAnswers.in(this.directory.resolve("answers"))
        );
    }

    private static ActionRelease release(ActionReleaseSource source, String tag) {
        return source.releases(SLUG).orElseThrow().named(tag).orElseThrow();
    }

    @Test
    void readsTheCommitBehindAnAnnotatedTag() {
        ActionReleases releases = this.source().releases(SLUG).orElseThrow();
        assertEquals(
            List.of(
                new ActionRelease("setup/v1.0.0", OLDER, "setup/", "1.0.0"),
                new ActionRelease("v6.1.0", COMMIT, "", "6.1.0")
            ), releases.listed()
        );
    }

    @Test
    void datesAReleaseByTheFeedAndOneOnNoPageByItsCommit() {
        GitHubReleases source = this.source();
        assertAll(
            () -> assertEquals(
                Instant.parse("2026-06-26T19:17:06Z"), source.date(SLUG, release(source, "v6.1.0"))
            ),
            () -> assertEquals(
                Instant.parse("2025-12-11T21:15:52Z"), source.date(SLUG, release(source, "setup/v1.0.0"))
            )
        );
    }

    @Test
    void followsTheFeedToTheNextPageBeforeItTurnsToTheCommit() {
        this.pages.put(
            SECOND_PAGE,
            RELEASES.replace("v6.1.0", "setup/v1.0.0").replace("2026-06-26T19:17:06Z", "2026-01-05T00:00:00Z")
        );
        GitHubReleases source = this.source();
        assertEquals(Instant.parse("2026-01-05T00:00:00Z"), source.date(SLUG, release(source, "setup/v1.0.0")));
    }

    @Test
    void stopsFollowingAFeedThatNeverEnds() {
        this.pages.put(SECOND_PAGE, RELEASES);
        GitHubReleases source = this.source();
        assertEquals(Instant.parse("2025-12-11T21:15:52Z"), source.date(SLUG, release(source, "setup/v1.0.0")));
    }

    @Test
    void readsNoAddressTwice() {
        GitHubReleases source = this.source();
        ActionRelease release = release(source, "setup/v1.0.0");
        source.date(SLUG, release);
        source.date(SLUG, release);
        assertEquals(List.of(FEED, REFERENCES, SECOND_PAGE, COMMIT_FEED), List.copyOf(this.asked));
    }

    @Test
    void tellsAMissingRepositoryFromAFailure() {
        GitHubReleases source = this.source();
        assertEquals(Optional.empty(), source.releases("octo/none"));
        this.pages.put(REFERENCES, "<html>Unavailable</html>");
        assertThrows(IllegalStateException.class, () -> source.releases(SLUG));
        this.pages.put(FEED, "<html>Unavailable</html>");
        assertThrows(IllegalStateException.class, () -> this.source().releases(SLUG));
    }

    @Test
    void answersFromTheLastAnswerWhileGitHubFails() {
        ActionReleases before = this.source().releases(SLUG).orElseThrow();
        this.pages.put(REFERENCES, "<html>Unavailable</html>");
        this.pages.put(FEED, "<html>Unavailable</html>");
        assertEquals(Optional.of(before), this.source().releases(SLUG));
    }

    @Test
    void refusesADateThatIsNone() {
        this.pages.put(FEED, RELEASES.replace("2026-06-26T19:17:06Z", "yesterday"));
        GitHubReleases source = this.source();
        ActionRelease release = release(source, "v6.1.0");
        assertThrows(IllegalStateException.class, () -> source.date(SLUG, release));
    }
}
