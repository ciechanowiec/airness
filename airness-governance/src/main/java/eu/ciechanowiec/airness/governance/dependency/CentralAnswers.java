package eu.ciechanowiec.airness.governance.dependency;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * Keeps each list of versions Maven Central answers with for the rest of the day in UTC, so the builds of one day
 * ask Central about an artifact once. Every build asks about every declared coordinate, and the many builds of a CI
 * run that start side by side from the addresses of a hosted runner meet Central's rate limit, whose HTTP 429 fails
 * the build however often the request is repeated.
 *
 * <p>Each answer is a file of its own in {@code ~/.cache/airness/maven-metadata}, named for its address by the
 * address's readable part and its SHA-256, and it holds the UTC date it was given on and the address before the
 * answer itself. An entry of an earlier day, of another address or one that cannot be read is no answer: the
 * address is asked again and the entry replaced. Only what the caller's fetch returns is kept, and the callers
 * return an answer only when Central answered with HTTP 200, so a rate limit, a server error or a failure to
 * connect is never kept and fails the build as before when no answer of the day is kept. An entry is written to a
 * temporary file beside it and moved into place in one step, so builds and modules that run side by side never read
 * an entry half written, and an answer that cannot be kept is still the answer: the next build asks again. Deleting
 * the folder makes every build ask Central anew.
 *
 * <p>Only an address of Maven Central's own hosts over HTTPS that names a {@code maven-metadata.xml} is kept. A
 * registry a test starts on this machine, a host that does not resolve and any other registry is asked every time,
 * because its answers may change within one run, as a test's do when it serves another list on the same port or
 * stops answering to prove that the check fails rather than passes.
 */
public final class CentralAnswers {

    private static final Set<String> CENTRAL_HOSTS = Set.of("repo1.maven.org", "repo.maven.apache.org");
    private static final String METADATA = "/maven-metadata.xml";
    private static final String HTTPS = "https";
    private static final char LINE = '\n';
    private static final Pattern UNREADABLE = Pattern.compile("[^A-Za-z0-9._-]+");
    private static final int READABLE_LIMIT = 100;

    private final Path directory;
    private final Clock clock;
    private final AtomicInteger kept;

    /**
     * Keeps the answers in a folder of its own and dates them by a clock of its own.
     *
     * @param directory the folder that holds one file per address
     * @param clock     the clock whose UTC date an answer is valid for
     */
    CentralAnswers(Path directory, Clock clock) {
        this.directory = directory;
        this.clock = clock;
        this.kept = new AtomicInteger();
    }

    /**
     * The answers kept in {@code ~/.cache/airness/maven-metadata}, which every build of this account shares.
     *
     * @return the answers of the account's home folder
     */
    public static CentralAnswers inHome() {
        return new CentralAnswers(
            Path.of(System.getProperty("user.home"), ".cache", "airness", "maven-metadata"), Clock.systemUTC()
        );
    }

    /**
     * The answer to an address, as kept today, or else as the fetch gives it, which is then kept.
     *
     * @param address the address that is asked
     * @param fetch   asks the address and returns only a successful answer, throwing for anything else
     * @return the answer
     */
    public String answer(String address, Supplier<String> fetch) {
        return keepable(address) ? this.keptOrFetched(address, fetch) : fetch.get();
    }

    /**
     * How many answers this instance gave from the ones kept today rather than by asking.
     *
     * @return the number of kept answers given
     */
    public int keptAnswers() {
        return this.kept.get();
    }

    /**
     * The folder the answers are kept in.
     *
     * @return the folder
     */
    public Path directory() {
        return this.directory;
    }

    private String keptOrFetched(String address, Supplier<String> fetch) {
        String header = LocalDate.ofInstant(this.clock.instant(), ZoneOffset.UTC).toString() + LINE + address + LINE;
        Path entry = this.directory.resolve(entryName(address));
        return read(entry, header).map(this::counted).orElseGet(() -> this.fetchAndKeep(entry, header, fetch));
    }

    private String counted(String keptAnswer) {
        this.kept.incrementAndGet();
        return keptAnswer;
    }

    private String fetchAndKeep(Path entry, String header, Supplier<String> fetch) {
        String fetched = fetch.get();
        this.keep(entry, header + fetched);
        return fetched;
    }

    private static boolean keepable(String address) {
        try {
            URI uri = new URI(address);
            String host = Optional.ofNullable(uri.getHost()).orElse("").toLowerCase(Locale.ROOT);
            boolean central = HTTPS.equalsIgnoreCase(uri.getScheme()) && CENTRAL_HOSTS.contains(host);
            boolean metadata = Optional.ofNullable(uri.getPath()).orElse("").endsWith(METADATA);
            boolean plain = Optional.ofNullable(uri.getRawQuery()).or(() -> Optional.ofNullable(uri.getRawFragment()))
                .isEmpty();
            return central && metadata && plain;
        } catch (URISyntaxException _) {
            // An address that is no URI is no address of Central's, and the fetch reports it as the caller does.
            return false;
        }
    }

    private static Optional<String> read(Path entry, String header) {
        try {
            String content = Files.readString(entry);
            return Optional.of(content).filter(text -> text.startsWith(header))
                .map(text -> text.substring(header.length()));
        } catch (IOException _) {
            // No entry, or one that cannot be read as text, is no answer, so the address is asked again.
            return Optional.empty();
        }
    }

    private void keep(Path entry, String content) {
        try {
            Files.createDirectories(this.directory);
            // A name no other build picks, created with the permissions of any file the account writes, so the
            // container of a CI job and the runner that saves and restores the folder can both read the entry.
            Path temporary = this.directory.resolve("%s.%s.partial".formatted(entry.getFileName(), UUID.randomUUID()));
            replace(entry, temporary, content);
        } catch (IOException _) {
            // An answer that cannot be kept is still the answer, so the build goes on and the next one asks again.
        }
    }

    // The entry changes in one step, from the old whole file to the new one, and the temporary file never stays.
    private static void replace(Path entry, Path temporary, String content) throws IOException {
        try {
            Files.writeString(temporary, content, StandardOpenOption.CREATE_NEW);
            Files.move(temporary, entry, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static String entryName(String address) {
        String path = URI.create(address).getPath();
        String directories = path.substring(1, path.length() - METADATA.length()).replace('/', '.');
        String readable = UNREADABLE.matcher(directories).replaceAll("_");
        String shortened = readable.length() > READABLE_LIMIT ? readable.substring(0, READABLE_LIMIT) : readable;
        return "%s-%s.txt".formatted(shortened, sha256(address));
    }

    private static String sha256(String address) {
        try {
            return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(address.getBytes(StandardCharsets.UTF_8))
            );
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }
}
