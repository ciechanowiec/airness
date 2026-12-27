package eu.ciechanowiec.airness.governance.action;

import eu.ciechanowiec.airness.governance.PublisherAnswers;
import eu.ciechanowiec.airness.governance.PublisherPage;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Reads the releases of an action from GitHub's own pages, which no anonymous rate limit throttles as it does
 * GitHub's API.
 *
 * <p>The commits come from the listing of references Git itself reads before a fetch, which names every tag and,
 * for an annotated tag, the commit behind it. The dates come from the feed of releases, which states when each was
 * last changed, ten to a page. A release on none of the first {@value #PAGES} pages is dated by its commit instead,
 * read from the feed of the commits at its tag, which can be weeks older than the release. No address is read twice.
 * The feed lists a plain tag without a release too, by a date its publisher writes, so a date proves nothing about a
 * publisher who was taken over.
 *
 * <p>GitHub answers for a private repository as it does for a missing one, so such a repository has no releases to
 * read here. No credential is sent, so that {@link PublisherAnswers} may keep every answer for a day GitHub cannot
 * be read.
 */
public final class GitHubReleases implements ActionReleaseSource {

    private static final String PUBLIC = "https://github.com/";
    // Kept for a repository an anonymous reader is not shown, so an outage of GitHub is told apart from it.
    private static final String UNLISTED = "";
    // How far the feed is followed. The newest release of an action whose repository tags hundreds of tools beside it
    // stands more than ten pages back.
    private static final int PAGES = 20;
    private static final String FEED = "<feed";
    private static final String ADVERTISEMENT = "# service=git-upload-pack";
    private static final String PEELED = "^{}";
    private static final Pattern TAG = Pattern.compile("(?<commit>[0-9a-f]{40}) refs/tags/(?<tag>[^\\s\\x00]+)");
    private static final Pattern RELEASED = Pattern.compile(
        "<id>tag:github\\.com,2008:Repository/\\d+/(?<tag>[^<]+)</id>\\s*<updated>(?<date>[^<]+)</updated>"
    );
    private static final Pattern COMMITTED = Pattern.compile(
        "<entry>.*?<updated>(?<date>[^<]+)</updated>", Pattern.DOTALL
    );

    private final String base;
    private final PublisherAnswers answers;
    // What each address answered, so no pin asks again for what another one already read.
    private final Map<String, String> pages;
    private final Map<String, Optional<ActionReleases>> read;

    /**
     * Reads from an address laid out as GitHub's.
     *
     * @param base    the address, ending in a slash
     * @param answers the last answers, which stand in while the address cannot be read
     */
    GitHubReleases(String base, PublisherAnswers answers) {
        this.base = base;
        this.answers = answers;
        this.pages = new HashMap<>();
        this.read = new HashMap<>();
    }

    /**
     * The releases GitHub publishes.
     *
     * @param answers the last answers, which stand in while GitHub cannot be read
     * @return the source
     */
    public static GitHubReleases published(PublisherAnswers answers) {
        return new GitHubReleases(PUBLIC, answers);
    }

    @Override
    public Optional<ActionReleases> releases(String slug) {
        return this.read.computeIfAbsent(
            slug, repository -> Optional.of(this.feed(this.firstPage(repository)))
                .filter(feed -> !UNLISTED.equals(feed))
                .map(_ -> ActionReleases.of(tags(this.references(repository))))
        );
    }

    @Override
    public Instant date(String slug, ActionRelease release) {
        return this.listed(slug, release.tag()).orElseGet(() -> this.committed(slug, release.tag()));
    }

    // Each page is asked for by the last tag of the one before it.
    private Optional<Instant> listed(String slug, String tag) {
        String first = this.firstPage(slug);
        String address = first;
        for (int page = 0; page < PAGES; page++) {
            List<MatchResult> entries = RELEASED.matcher(this.feed(address)).results().toList();
            Optional<MatchResult> entry = entries.stream().filter(one -> one.group("tag").equals(tag)).findFirst();
            if (entry.isPresent() || entries.isEmpty()) {
                return entry.map(GitHubReleases::instant);
            }
            address = first + "?after=" + encoded(entries.getLast().group("tag"));
        }
        return Optional.empty();
    }

    private Instant committed(String slug, String tag) {
        String address = this.base + slug + "/commits/" + encoded(tag).replace("%2F", "/") + ".atom";
        String feed = this.read(address, () -> PublisherPage.listing(address, GitHubReleases::commits));
        return instant(commits(feed).getFirst());
    }

    private static List<MatchResult> commits(CharSequence feed) {
        return COMMITTED.matcher(feed).results().limit(1).toList();
    }

    private String firstPage(String slug) {
        return this.base + slug + "/releases.atom";
    }

    private String feed(String address) {
        return this.read(
            address, () -> PublisherPage.fetched(address).map(page -> entriesAt(address, page)).orElse(UNLISTED)
        );
    }

    private String read(String address, Supplier<String> fetch) {
        return this.pages.computeIfAbsent(address, asked -> this.answers.answer(asked, fetch));
    }

    private static String encoded(String tag) {
        return URLEncoder.encode(tag, StandardCharsets.UTF_8);
    }

    // Only the tags are kept, since the listing names every pull request of the repository beside them.
    private String references(String slug) {
        String address = this.base + slug + "/info/refs?service=git-upload-pack";
        Function<String, Collection<String>> announced = page -> page.contains(ADVERTISEMENT) ? List.of(page)
            : List.of();
        return this.answers.answer(
            address, () -> TAG.matcher(PublisherPage.listing(address, announced)).results()
                .map(MatchResult::group)
                .collect(Collectors.joining("\n"))
        );
    }

    // An annotated tag is listed twice, as itself and then, with a mark after its name, as the commit it points to.
    private static Map<String, String> tags(CharSequence references) {
        Map<String, String> tags = new HashMap<>();
        TAG.matcher(references).results().forEach(
            reference -> {
                String tag = reference.group("tag");
                String commit = reference.group("commit");
                if (tag.endsWith(PEELED)) {
                    tags.put(tag.substring(0, tag.length() - PEELED.length()), commit);
                } else {
                    tags.putIfAbsent(tag, commit);
                }
            }
        );
        return tags;
    }

    // The entries alone, since the notes of every release stand beside them. A page of another kind, as an error page
    // is, never replaces the last answer.
    private static String entriesAt(String address, String page) {
        if (!page.contains(FEED)) {
            throw new IllegalStateException(address + " answered with a page that is no feed");
        }
        return RELEASED.matcher(page).results().map(MatchResult::group).collect(
            Collectors.joining("\n", FEED + ">\n", "")
        );
    }

    private static Instant instant(MatchResult entry) {
        String date = entry.group("date");
        try {
            return Instant.parse(date);
        } catch (DateTimeParseException exception) {
            throw new IllegalStateException("GitHub dates a release by " + date + ", which is no date", exception);
        }
    }
}
