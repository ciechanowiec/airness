package eu.ciechanowiec.airness.governance;

import eu.ciechanowiec.airness.governance.AnswerFolder.Kept;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * Keeps the last answer each publisher gave about its releases, so an outage of one publisher does not stop every
 * build that asks how fresh its versions are.
 *
 * <p>A publisher is asked on every build, and its answer is kept. When it cannot be read, the answer kept of the
 * last {@value #DAYS} days stands in, and {@link #standIns()} names it for the build to warn about. Its host is then
 * asked in this run only what no recent answer covers, so an outage costs the retries of one request rather than of
 * every address. Freshness moves over months, so an answer a few days old reaches the same verdict. Without such an
 * answer the failure reaches the build as it was. Nothing but freshness and the support dates of AWS services
 * reads an answer here: a check that needs data of the day, such as the one for known vulnerabilities, never does.
 *
 * <p>Maven Central is asked once a day in UTC about an artifact rather than on every build. Every build asks about
 * every declared coordinate, and the many builds of a CI run that start side by side from the addresses of a hosted
 * runner meet Central's rate limit, whose HTTP 429 fails the build however often the request is repeated.
 *
 * <p>The answers stand in {@code ~/.cache/airness/publisher-answers}, as {@link AnswerFolder} describes. Only what the
 * caller's fetch returns is kept, and the callers return an answer only when the publisher gave one, so a rate limit,
 * a server error or a failure to connect is never kept. An answer of a later day is no answer. Deleting the folder
 * makes every build ask anew.
 *
 * <p>The shared folder keeps only what another machine answered over HTTPS. A registry a test starts on this machine
 * is asked every time, because its answers may change within one run, as a test's do when it serves another list on
 * the same port or stops answering to prove that the check fails rather than passes.
 */
public final class PublisherAnswers {

    private static final int DAYS = 7;
    private static final Set<String> CENTRAL_HOSTS = Set.of("repo1.maven.org", "repo.maven.apache.org");
    private static final String HTTPS = "https";
    private static final Pattern LOCAL = Pattern.compile("(?i)(?:.*\\.)?localhost|127\\..*|\\[.*");

    private final AnswerFolder folder;
    private final Clock clock;
    private final boolean shared;
    private final AtomicInteger kept;
    private final List<String> standIns;
    // The hosts an answer stood in for in this run.
    private final Set<String> unread;

    /**
     * Keeps the answers in one folder and dates them by one clock.
     *
     * @param directory the folder that holds one file per address
     * @param clock     the clock whose UTC date an answer is given on
     * @param shared    whether other builds read the folder too, so it keeps nothing this machine answered
     */
    PublisherAnswers(Path directory, Clock clock, boolean shared) {
        this.folder = new AnswerFolder(directory);
        this.clock = clock;
        this.shared = shared;
        this.kept = new AtomicInteger();
        this.standIns = new CopyOnWriteArrayList<>();
        this.unread = ConcurrentHashMap.newKeySet();
    }

    /**
     * The answers kept in {@code ~/.cache/airness/publisher-answers}, which every build of this account shares.
     *
     * @return the answers of the account's home folder
     */
    public static PublisherAnswers inHome() {
        return new PublisherAnswers(
            Path.of(System.getProperty("user.home"), ".cache", "airness", "publisher-answers"), Clock.systemUTC(), true
        );
    }

    /**
     * The answers kept in a folder no other build reads, those of this machine included.
     *
     * @param directory the folder
     * @return the answers
     */
    public static PublisherAnswers in(Path directory) {
        return new PublisherAnswers(directory, Clock.systemUTC(), false);
    }

    /**
     * The answer to an address: the one Maven Central gave today, or else the one the fetch gives, which is then
     * kept, or else the last one kept, when the fetch fails.
     *
     * @param address the address that is asked, without a credential
     * @param fetch   asks the address and returns only a successful answer, throwing {@link IllegalStateException}
     *                or {@link UncheckedIOException} when it cannot be read
     * @return the answer
     */
    public String answer(String address, Supplier<String> fetch) {
        if (!this.keepable(address)) {
            return fetch.get();
        }
        Optional<Kept> last = this.last(address);
        return last.filter(answer -> askedDaily(address) && answer.given().equals(this.today()))
            .map(this::counted)
            .orElseGet(() -> this.asked(address, last, fetch));
    }

    /**
     * How many answers this instance gave from the ones Maven Central gave today rather than by asking.
     *
     * @return the number of kept answers given
     */
    public int keptAnswers() {
        return this.kept.get();
    }

    /**
     * Every kept answer that stood in for a publisher that could not be read, one line each, for a warning.
     *
     * @return the lines, in the order the answers were asked for
     */
    public List<String> standIns() {
        return List.copyOf(this.standIns);
    }

    /**
     * The folder the answers are kept in.
     *
     * @return the folder
     */
    public Path directory() {
        return this.folder.directory();
    }

    private String counted(Kept answer) {
        this.kept.incrementAndGet();
        return answer.text();
    }

    private String asked(String address, Optional<Kept> last, Supplier<String> fetch) {
        return last.filter(_ -> host(address).filter(this.unread::contains).isPresent())
            .map(answer -> this.standingIn(address, answer, "its host failed earlier in this run"))
            .orElseGet(() -> this.fetched(address, last, fetch));
    }

    private String fetched(String address, Optional<Kept> last, Supplier<String> fetch) {
        try {
            String fetched = fetch.get();
            this.folder.keep(address, new Kept(this.today(), fetched));
            return fetched;
        } catch (IllegalStateException | UncheckedIOException exception) {
            Kept standIn = last.orElseThrow(() -> exception);
            host(address).ifPresent(this.unread::add);
            return this.standingIn(address, standIn, String.valueOf(exception.getMessage()));
        }
    }

    private String standingIn(String address, Kept answer, String reason) {
        this.standIns.add(
            "%s could not be read, so its answer of %s stands in: %s".formatted(address, answer.given(), reason)
        );
        return answer.text();
    }

    private LocalDate today() {
        return LocalDate.ofInstant(this.clock.instant(), ZoneOffset.UTC);
    }

    // The answer kept of an address, as long as it is recent enough to stand in.
    private Optional<Kept> last(String address) {
        LocalDate today = this.today();
        return this.folder.last(address).filter(
            answer -> !answer.given().isAfter(today) && !answer.given().isBefore(today.minusDays(DAYS))
        );
    }

    // An address that carries a user name or password is never written to a file.
    private boolean keepable(String address) {
        return parsed(address)
            .filter(uri -> Optional.ofNullable(uri.getRawUserInfo()).isEmpty())
            .filter(uri -> !this.shared || HTTPS.equalsIgnoreCase(uri.getScheme()))
            .flatMap(uri -> Optional.ofNullable(uri.getHost()))
            .filter(host -> !this.shared || !LOCAL.matcher(host).matches())
            .isPresent();
    }

    // Only the version metadata of an artifact on Maven Central, whose rate limit the builds of one day meet.
    private static boolean askedDaily(String address) {
        return address.endsWith(AnswerFolder.METADATA) && host(address).filter(CENTRAL_HOSTS::contains).isPresent();
    }

    private static Optional<String> host(String address) {
        return parsed(address).flatMap(uri -> Optional.ofNullable(uri.getHost()))
            .map(host -> host.toLowerCase(Locale.ROOT));
    }

    private static Optional<URI> parsed(String address) {
        try {
            return Optional.of(new URI(address));
        } catch (URISyntaxException _) {
            // An address that is no URI is kept nowhere, and the fetch reports it as the caller does.
            return Optional.empty();
        }
    }
}
