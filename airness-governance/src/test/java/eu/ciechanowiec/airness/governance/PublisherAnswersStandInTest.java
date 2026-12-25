package eu.ciechanowiec.airness.governance;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The last answer of a publisher stands in for a week while the publisher cannot be read, and the build is told.
 */
class PublisherAnswersStandInTest {

    private static final String MAVEN
        = "https://repo1.maven.org/maven2/org/apache/maven/apache-maven/maven-metadata.xml";
    private static final String GITHUB = "https://github.com/adoptium/temurin25-binaries/releases/latest";
    private static final String ANSWER = "<metadata><version>3.10.3</version></metadata>";
    private static final Clock EVENING = Clock.fixed(Instant.parse("2026-12-14T23:59:00Z"), ZoneOffset.UTC);
    private static final Clock MORNING = Clock.fixed(Instant.parse("2026-12-15T00:01:00Z"), ZoneOffset.UTC);
    private static final Clock LAST_DAY = Clock.fixed(Instant.parse("2026-12-21T23:59:00Z"), ZoneOffset.UTC);
    private static final Clock TOO_LATE = Clock.fixed(Instant.parse("2026-12-22T00:01:00Z"), ZoneOffset.UTC);

    @TempDir
    private Path home;

    @Test
    void letsAnAnswerOfTheLastWeekStandInWhileThePublisherCannotBeRead() {
        this.answers(EVENING).answer(MAVEN, () -> ANSWER);
        PublisherAnswers week = this.answers(LAST_DAY);
        assertEquals(ANSWER, week.answer(MAVEN, PublisherAnswersStandInTest::outage));
        assertAll(
            () -> assertEquals(
                List.of(
                    MAVEN + " could not be read, so its answer of 2026-12-14 stands in: Registry returned 429 for "
                        + MAVEN
                ),
                week.standIns(), "the build is told what stood in, for how long and why"
            ),
            () -> assertEquals(0, week.keptAnswers(), "which is no answer of the day"),
            () -> assertTrue(
                this.entry().startsWith("2026-12-14\n"),
                "and the answer keeps its date, so an outage cannot prolong it"
            ),
            () -> assertThrows(
                IllegalStateException.class,
                () -> this.answers(TOO_LATE).answer(MAVEN, PublisherAnswersStandInTest::outage),
                "an answer older than a week stands in for nothing"
            )
        );
    }

    @Test
    void letsAnAnswerStandInForAPublisherThatCannotBeReached() {
        this.answers(EVENING).answer(GITHUB, () -> ANSWER);
        PublisherAnswers nextDay = this.answers(MORNING);
        assertEquals(
            ANSWER, nextDay.answer(
                GITHUB, () -> {
                    throw new UncheckedIOException(new IOException("no route"));
                }
            )
        );
        assertEquals(1, nextDay.standIns().size());
    }

    @Test
    void asksAFailingHostOnlyWhatNoRecentAnswerCovers() {
        String plugin = MAVEN.replace("apache-maven", "maven-plugin");
        String unknown = MAVEN.replace("apache-maven", "unknown");
        PublisherAnswers before = this.answers(EVENING);
        List.of(MAVEN, plugin, GITHUB).forEach(address -> before.answer(address, () -> ANSWER));
        PublisherAnswers down = this.answers(MORNING);
        AtomicInteger asked = new AtomicInteger();
        Supplier<String> failing = () -> {
            asked.incrementAndGet();
            return outage();
        };
        assertAll(
            () -> assertEquals(ANSWER, down.answer(MAVEN, failing)),
            () -> assertEquals(ANSWER, down.answer(plugin, failing)),
            () -> assertEquals(1, asked.get(), "one failure tells that Central is down"),
            () -> assertEquals(2, down.standIns().size(), "and the build is warned about both answers"),
            () -> assertThrows(IllegalStateException.class, () -> down.answer(unknown, failing)),
            () -> assertEquals(2, asked.get(), "an address without a recent answer is still asked"),
            () -> assertEquals("newer", down.answer(GITHUB, () -> "newer"), "and so is another host")
        );
    }

    @Test
    void readsNoAnswerOfALaterDay() {
        this.answers(MORNING).answer(GITHUB, () -> ANSWER);
        PublisherAnswers dayBefore = this.answers(EVENING);
        assertThrows(IllegalStateException.class, () -> dayBefore.answer(GITHUB, PublisherAnswersStandInTest::outage));
    }

    @Test
    void asksEveryPublisherButCentralOnEveryBuild() {
        PublisherAnswers answers = this.answers(EVENING);
        String newer = "<metadata><version>3.10.4</version></metadata>";
        assertAll(
            () -> assertEquals(ANSWER, answers.answer(GITHUB, () -> ANSWER)),
            () -> assertEquals(newer, answers.answer(GITHUB, () -> newer), "the newest answer counts"),
            () -> assertEquals(
                newer, answers.answer(GITHUB, PublisherAnswersStandInTest::outage), "and is the one that stands in"
            ),
            () -> assertEquals(0, answers.keptAnswers())
        );
    }

    private PublisherAnswers answers(Clock clock) {
        return new PublisherAnswers(this.home, clock, true);
    }

    @SneakyThrows
    private String entry() {
        try (Stream<Path> files = Files.list(this.home)) {
            return Files.readString(files.findFirst().orElseThrow());
        }
    }

    private static String outage() {
        throw new IllegalStateException("Registry returned 429 for " + MAVEN);
    }
}
