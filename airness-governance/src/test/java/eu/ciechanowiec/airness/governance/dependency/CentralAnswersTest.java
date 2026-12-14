package eu.ciechanowiec.airness.governance.dependency;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.maven.DeclaredCoordinate;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Maven Central's answers are kept for the UTC day they were given on, one file per address, and only answers are
 * kept: a failure is never kept, so a build with no answer of the day fails when Central refuses it, and an address
 * of any other host is asked every time.
 */
class CentralAnswersTest {

    private static final String CENTRAL = "https://repo1.maven.org/maven2/";
    private static final String MAVEN = CENTRAL + "org/apache/maven/apache-maven/maven-metadata.xml";
    private static final String MAVEN_ANSWER = "<metadata><version>3.10.3</version></metadata>";
    private static final Clock EVENING = Clock.fixed(Instant.parse("2026-12-14T23:59:00Z"), ZoneOffset.UTC);
    private static final Clock MORNING = Clock.fixed(Instant.parse("2026-12-15T00:01:00Z"), ZoneOffset.UTC);
    private static final Clock LATE_EAST = Clock.fixed(Instant.parse("2026-12-15T21:00:00Z"), ZoneOffset.ofHours(5));
    private static final int BUILDS = 8;

    @TempDir
    private Path home;

    private final AtomicInteger asked;

    // Entries that cannot be read: bytes that are no UTF-8, nothing, a date alone, another address and no date.
    private final List<byte[]> corruptions;

    CentralAnswersTest() {
        this.asked = new AtomicInteger();
        this.corruptions = List.of(
            new byte[] {(byte) 0xC3, (byte) 0x28, (byte) 0xFF},
            "".getBytes(StandardCharsets.UTF_8),
            "2026-12-14".getBytes(StandardCharsets.UTF_8),
            ("2026-12-14\nhttps://repo1.maven.org/maven2/other/maven-metadata.xml\n" + MAVEN_ANSWER)
                .getBytes(StandardCharsets.UTF_8),
            ("not a date\n" + MAVEN + "\n" + MAVEN_ANSWER).getBytes(StandardCharsets.UTF_8)
        );
    }

    @Test
    void answersFromTheEntryAnEarlierBuildKeptThatDay() {
        CentralAnswers first = this.answers(EVENING);
        CentralAnswers second = this.answers(EVENING);
        assertAll(
            () -> assertEquals(MAVEN_ANSWER, first.answer(MAVEN, this.central(MAVEN_ANSWER))),
            () -> assertEquals(MAVEN_ANSWER, second.answer(MAVEN, this.central("<metadata/>"))),
            () -> assertEquals(MAVEN_ANSWER, second.answer(MAVEN, this.central("<metadata/>"))),
            () -> assertEquals(1, this.asked.get(), "Central is asked once that day, by the first build"),
            () -> assertEquals(0, first.keptAnswers(), "the first build asked"),
            () -> assertEquals(2, second.keptAnswers(), "and the later one read what it kept, twice")
        );
    }

    @Test
    void asksAgainOnTheNextDayInUtcAndReplacesTheEntry() {
        this.answers(EVENING).answer(MAVEN, this.central(MAVEN_ANSWER));
        CentralAnswers nextDay = this.answers(MORNING);
        String newer = "<metadata><version>3.10.4</version></metadata>";
        assertAll(
            () -> assertEquals(newer, nextDay.answer(MAVEN, this.central(newer))),
            () -> assertEquals(2, this.asked.get(), "an entry of yesterday is no answer two minutes after midnight"),
            () -> assertEquals(newer, this.answers(LATE_EAST).answer(MAVEN, this.central(MAVEN_ANSWER))),
            () -> assertEquals(2, this.asked.get(), "and a clock where it is already the next day reads the UTC day"),
            () -> assertEquals(1, this.entries().size(), "the entry was replaced rather than added to"),
            () -> assertTrue(Files.readString(this.entries().getFirst()).startsWith("2026-12-15\n" + MAVEN + "\n"))
        );
    }

    @Test
    void neverKeepsAFailureSoCentralIsAskedAgain() {
        CentralAnswers answers = this.answers(EVENING);
        IllegalStateException refused = assertThrows(
            IllegalStateException.class, () -> answers.answer(MAVEN, this.refusal())
        );
        assertAll(
            () -> assertTrue(String.valueOf(refused.getMessage()).contains("429"), "the refusal reaches the build"),
            () -> assertTrue(this.entries().isEmpty(), "and nothing is kept of it"),
            () -> assertEquals(MAVEN_ANSWER, answers.answer(MAVEN, this.central(MAVEN_ANSWER))),
            () -> assertEquals(2, this.asked.get(), "so the next build asks Central again")
        );
    }

    @Test
    @SneakyThrows
    void failsClosedWhenNoAnswerOfTheDayIsKeptAndCentralRefuses() {
        this.answers(EVENING).answer(MAVEN, this.central(MAVEN_ANSWER));
        CentralAnswers nextDay = this.answers(MORNING);
        assertThrows(
            IllegalStateException.class, () -> nextDay.answer(MAVEN, this.refusal()),
            "yesterday's answer never stands in for a refusal today"
        );
        assertTrue(
            Files.readString(this.entries().getFirst()).startsWith("2026-12-14\n"),
            "and the refusal left yesterday's entry as it was, for the next build to ask about again"
        );
    }

    @Test
    void asksAgainAboutAnEntryThatCannotBeRead() {
        this.answers(EVENING).answer(MAVEN, this.central(MAVEN_ANSWER));
        Path entry = this.entries().getFirst();
        this.corruptions.forEach(corruption -> this.assertAskedAgainAfter(entry, corruption));
        assertAll(
            () -> assertEquals(
                1 + this.corruptions.size(), this.asked.get(), "each corrupt entry was asked about again"
            ),
            () -> assertEquals(MAVEN_ANSWER, this.answers(EVENING).answer(MAVEN, this.refusal())),
            () -> assertEquals(1 + this.corruptions.size(), this.asked.get(), "and replaced by an entry that reads")
        );
    }

    @Test
    void writesEachEntryWholeAndLeavesNoPartialFileBehind() {
        List<String> answered = this.sideBySide();
        List<String> bodies = IntStream.range(0, BUILDS).mapToObj(CentralAnswersTest::body).toList();
        assertAll(
            () -> assertTrue(bodies.containsAll(answered), "every build got a whole answer: " + answered),
            () -> assertEquals(1, this.entries().size(), "one entry is left, and no temporary file beside it"),
            () -> assertTrue(
                bodies.contains(this.answers(EVENING).answer(MAVEN, this.refusal())),
                "and the entry left in place is one of the answers, whole"
            )
        );
    }

    @Test
    @SneakyThrows
    void keepsAnEntryWithThePermissionsOfAnyFileTheAccountWrites() {
        this.answers(EVENING).answer(MAVEN, this.central(MAVEN_ANSWER));
        Path ordinary = Files.writeString(this.home.resolve("ordinary.txt"), MAVEN_ANSWER);
        assertEquals(
            Files.getPosixFilePermissions(ordinary), Files.getPosixFilePermissions(this.entries().getFirst()),
            "the runner that saves the folder and the container that reads it are not always the same account"
        );
    }

    @Test
    void keepsAnEntryForEachAddressAndNamesItReadably() {
        CentralAnswers answers = this.answers(EVENING);
        String mirror = MAVEN.replace("repo1.maven.org", "repo.maven.apache.org");
        String plugin = "https://repo1.maven.org/maven2/org/sample/sample-plugin/maven-metadata.xml";
        answers.answer(MAVEN, this.central(MAVEN_ANSWER));
        answers.answer(mirror, this.central("<metadata>mirror</metadata>"));
        answers.answer(plugin, this.central("<metadata>plugin</metadata>"));
        List<String> names = this.entries().stream().map(path -> path.getFileName().toString()).sorted().toList();
        assertAll(
            () -> assertEquals("<metadata>mirror</metadata>", answers.answer(mirror, this.refusal())),
            () -> assertEquals("<metadata>plugin</metadata>", answers.answer(plugin, this.refusal())),
            () -> assertEquals(3, names.size(), "one entry per address: " + names),
            () -> assertTrue(
                names.getFirst().matches("maven2\\.org\\.apache\\.maven\\.apache-maven-[0-9a-f]{64}\\.txt"),
                names.getFirst()
            ),
            () -> assertTrue(names.getLast().startsWith("maven2.org.sample.sample-plugin-"), names.getLast())
        );
    }

    @Test
    void asksEveryTimeAboutAnAddressThatIsNotCentralsMetadata() {
        List<String> addresses = List.of(
            "http://127.0.0.1:41234/org/apache/maven/apache-maven/maven-metadata.xml",
            "https://localhost/maven2/org/apache/maven/apache-maven/maven-metadata.xml",
            "https://[::1]/maven2/org/apache/maven/apache-maven/maven-metadata.xml",
            "https://registry.example.invalid/maven2/org/apache/maven/apache-maven/maven-metadata.xml",
            "http://repo1.maven.org/maven2/org/apache/maven/apache-maven/maven-metadata.xml",
            "https://repo1.maven.org/maven2/org/apache/maven/apache-maven/3.10.3/apache-maven-3.10.3.pom",
            MAVEN + "?fresh=true",
            "https://repo1.maven.org/maven2/a b/maven-metadata.xml",
            "https://api.adoptium.net/v3/info/available_releases"
        );
        CentralAnswers answers = this.answers(EVENING);
        addresses.forEach(address -> answers.answer(address, this.central(MAVEN_ANSWER)));
        addresses.forEach(address -> answers.answer(address, this.central(MAVEN_ANSWER)));
        assertAll(
            () -> assertEquals(2 * addresses.size(), this.asked.get(), "each address was asked both times"),
            () -> assertEquals(0, answers.keptAnswers()),
            () -> assertFalse(Files.exists(this.home.resolve("maven-metadata")), "and nothing was kept")
        );
    }

    @Test
    @SneakyThrows
    void stillAnswersWhenTheFolderCannotBeWritten() {
        Path occupied = Files.writeString(this.home.resolve("occupied"), "a file where the folder would be");
        CentralAnswers answers = new CentralAnswers(occupied, EVENING);
        assertAll(
            () -> assertEquals(MAVEN_ANSWER, answers.answer(MAVEN, this.central(MAVEN_ANSWER))),
            () -> assertEquals(MAVEN_ANSWER, answers.answer(MAVEN, this.central(MAVEN_ANSWER))),
            () -> assertEquals(2, this.asked.get(), "an answer that could not be kept is asked for again")
        );
    }

    @Test
    void readsTheVersionsOfADependencyFromTheAnswerKeptThatDay() {
        CentralAnswers answers = this.answers(EVENING);
        answers.answer(
            CENTRAL + "sample/library/maven-metadata.xml", this.central(MAVEN_ANSWER.replace("3.10.3", "3.0.0"))
        );
        DependencyFreshnessCheck check = new DependencyFreshnessCheck(
            List.of(new OwnedCoordinate("pom.xml", new DeclaredCoordinate("sample", "library", "1.0.0"))),
            CENTRAL, answers
        );
        assertAll(
            () -> assertEquals(1, answers.keptAnswers(), "the check read the kept answer rather than asking Central"),
            () -> assertEquals("3.0.0", check.updates().getFirst().latest()),
            () -> assertEquals(1, this.asked.get())
        );
    }

    @Test
    void keepsTheAnswersOfTheHomeFolder() {
        Path expected = Path.of(System.getProperty("user.home"), ".cache", "airness", "maven-metadata");
        assertEquals(expected, CentralAnswers.inHome().directory());
    }

    private CentralAnswers answers(Clock clock) {
        return new CentralAnswers(this.home.resolve("maven-metadata"), clock);
    }

    private Supplier<String> central(String answer) {
        return new Answering(this.asked, answer);
    }

    private Supplier<String> refusal() {
        return new Refusing(this.asked);
    }

    @SneakyThrows
    private void assertAskedAgainAfter(Path entry, byte[] corruption) {
        Files.write(entry, corruption);
        assertEquals(MAVEN_ANSWER, this.answers(EVENING).answer(MAVEN, this.central(MAVEN_ANSWER)));
    }

    @SneakyThrows
    private List<String> sideBySide() {
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<String>> answers = IntStream.range(0, BUILDS).mapToObj(
                build -> pool.submit(
                    () -> {
                        start.await();
                        return this.answers(EVENING).answer(MAVEN, this.central(body(build)));
                    }
                )
            ).toList();
            start.countDown();
            return answers.stream().map(CentralAnswersTest::result).toList();
        }
    }

    @SneakyThrows
    private static String result(Future<String> answer) {
        return answer.get();
    }

    private static String body(int build) {
        return "<metadata>%s</metadata>".formatted("<version>1.0.%d</version>".formatted(build).repeat(2000));
    }

    @SneakyThrows
    private List<Path> entries() {
        Path directory = this.home.resolve("maven-metadata");
        if (!Files.isDirectory(directory)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(directory)) {
            return files.sorted().toList();
        }
    }

    /**
     * Central answering as a build meets it, each request counted.
     *
     * @param asked  how often Central was asked
     * @param answer what it answers with
     */
    private record Answering(AtomicInteger asked, String answer) implements Supplier<String> {

        @Override
        public String get() {
            this.asked.incrementAndGet();
            return this.answer;
        }
    }

    /**
     * Central refusing with HTTP 429, as it refuses the many builds of a hosted runner, each request counted.
     *
     * @param asked how often Central was asked
     */
    private record Refusing(AtomicInteger asked) implements Supplier<String> {

        @Override
        public String get() {
            this.asked.incrementAndGet();
            throw new IllegalStateException("Registry returned 429 for " + MAVEN);
        }
    }
}
