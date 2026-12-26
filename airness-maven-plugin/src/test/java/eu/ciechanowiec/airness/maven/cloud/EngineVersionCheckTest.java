package eu.ciechanowiec.airness.maven.cloud;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import eu.ciechanowiec.airness.governance.PublisherAnswers;
import eu.ciechanowiec.airness.governance.container.NamedImage;
import eu.ciechanowiec.airness.maven.ArchiveServer;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The support of a version is judged by the dates endoflife.date publishes, a later version is asked for only where
 * the listing names one, and a database agrees with the container the repository runs.
 */
class EngineVersionCheckTest {

    private static final LocalDate TODAY = LocalDate.parse("2026-12-26");
    private static final String PLACE = "infra/live: aws.main";

    private final ArchiveServer server;
    private final SupportCalendar calendar;

    EngineVersionCheckTest(@TempDir Path answers) {
        this.server = new ArchiveServer();
        this.calendar = new SupportCalendar(this.server.uri("/").toString(), PublisherAnswers.in(answers));
    }

    @AfterEach
    void stop() {
        this.server.close();
    }

    private EngineVersionCheck check(AwsEngine engine, String version, NamedImage... images) {
        return new EngineVersionCheck(
            new ConfiguredEngines(List.of(new EngineVersion(engine, version, PLACE, true)), List.of()),
            this.calendar, List.of(images), TODAY
        );
    }

    private List<String> support(AwsEngine engine, String version) {
        return this.check(engine, version).findings().getFirst().offences();
    }

    // Each release as its name and the last day of its support, separated by a space.
    private void list(AwsEngine engine, String... releases) {
        String field = engine.support();
        String title = "eoas".equals(field) ? "isEoas" : "isEol";
        String listed = Stream.of(releases).map(release -> release.split(" ", 2)).map(
            parts -> "{\"name\": \"%s\", \"%sFrom\": %s, \"%s\": %s}".formatted(
                parts[0], field, "null".equals(parts[1]) ? parts[1] : '"' + parts[1] + '"', title,
                !"null".equals(parts[1]) && LocalDate.parse(parts[1]).isBefore(TODAY)
            )
        ).collect(Collectors.joining(","));
        this.server.serve(
            "/" + engine.listing() + "/", ("{\"result\": {\"releases\": [" + listed + "]}}").getBytes(UTF_8)
        );
    }

    @Test
    void failsAVersionWhoseSupportEndedOrEndsSoon() {
        this.list(AwsEngine.EKS, "1.37 2027-12-01", "1.36 2027-08-02", "1.35 2027-03-27", "1.34 2026-12-02");
        assertAll(
            () -> assertEquals(
                List.of(
                    PLACE + ": Amazon EKS 1.34: standard support ended on 2026-12-02; move to 1.36 or 1.37"
                ),
                this.support(AwsEngine.EKS, "1.34")
            ),
            () -> assertEquals(
                List.of(PLACE + ": Amazon EKS 1.35: standard support ends on 2027-03-27; move to 1.36 or 1.37"),
                this.support(AwsEngine.EKS, "1.35")
            ),
            () -> assertEquals(List.of(), this.support(AwsEngine.EKS, "1.36"))
        );
    }

    @Test
    void asksForNoVersionTheListingDoesNotName() {
        this.list(AwsEngine.ELASTICACHE_REDIS, "7 null", "6 2027-01-31");
        this.list(AwsEngine.RDS_POSTGRESQL, "18 2027-02-28", "17 2026-11-30");
        EngineVersionCheck last = this.check(AwsEngine.RDS_POSTGRESQL, "18");
        String ending = PLACE + ": Amazon RDS for PostgreSQL 18: standard support ends on 2027-02-28;"
            + " no later version is listed yet";
        assertAll(
            () -> assertEquals(List.of(), this.support(AwsEngine.ELASTICACHE_REDIS, "7.1"), "no end is announced"),
            () -> assertEquals(1, this.support(AwsEngine.ELASTICACHE_REDIS, "6.x").size()),
            () -> assertEquals(List.of(), last.findings().getFirst().offences()),
            () -> assertEquals(List.of(ending), last.notes()),
            () -> assertEquals(
                List.of(
                    PLACE + ": Amazon RDS for PostgreSQL 17.4: standard support ended on 2026-11-30;"
                        + " no later version is listed yet"
                ),
                this.support(AwsEngine.RDS_POSTGRESQL, "17.4")
            )
        );
    }

    @Test
    void offersALambdaRuntimeOfTheSameLanguage() {
        this.list(
            AwsEngine.LAMBDA, "nodejs26.x 2029-04-30", "java17.al2023 2029-06-30", "java25 2029-06-30",
            "nodejs22.x 2027-04-30", "java17 2027-06-01", "python3.15 2029-06-30"
        );
        assertAll(
            () -> assertEquals(
                List.of(PLACE + ": AWS Lambda nodejs22.x: standard support ends on 2027-04-30; move to nodejs26.x"),
                this.support(AwsEngine.LAMBDA, "nodejs22.x")
            ),
            () -> assertEquals(
                List.of(
                    PLACE + ": AWS Lambda java17: standard support ends on 2027-06-01; move to java17.al2023 or java25"
                ),
                this.support(AwsEngine.LAMBDA, "java17")
            )
        );
    }

    @Test
    void readsTheListingsThatNameMinorVersionsOrVersionsOfTheirOwn() {
        this.list(AwsEngine.RDS_MYSQL, "9.7 2031-07-31", "8.4.9 2029-07-31", "8.4.8 2029-07-31", "8.0.46 2026-07-31");
        this.list(AwsEngine.AURORA_MYSQL, "8.4 2032-04-30", "3 2028-04-30", "2 2024-10-31");
        String moved = "Amazon Aurora MySQL 5.7: standard support ended on 2024-10-31; move to 3 or 8.4";
        assertAll(
            () -> assertEquals(List.of(), this.support(AwsEngine.RDS_MYSQL, "8.4")),
            () -> assertEquals(
                List.of(PLACE + ": Amazon RDS for MySQL 8.0: standard support ended on 2026-07-31; move to 8.4 or 9.7"),
                this.support(AwsEngine.RDS_MYSQL, "8.0")
            ),
            () -> assertEquals(List.of(), this.support(AwsEngine.AURORA_MYSQL, "8.0.mysql_aurora.3.08.0")),
            () -> assertEquals(List.of(), this.support(AwsEngine.AURORA_MYSQL, "8.0")),
            () -> assertEquals(List.of(), this.support(AwsEngine.AURORA_MYSQL, "8.4.mysql_aurora.8.4.7")),
            () -> assertEquals(List.of(PLACE + ": " + moved), this.support(AwsEngine.AURORA_MYSQL, "5.7"))
        );
    }

    @Test
    void judgesValkeyByItsOwnDatesWithoutNamingAVersion() {
        this.list(AwsEngine.ELASTICACHE_VALKEY, "9.2 2031-11-19", "9.0 2027-01-21", "8.1 2030-03-31");
        EngineVersionCheck own = this.check(AwsEngine.ELASTICACHE_VALKEY, "8.2");
        assertAll(
            () -> assertEquals(
                List.of(
                    PLACE + ": Amazon ElastiCache for Valkey 9.0: standard support ends on 2027-01-21; these are the"
                        + " dates of Valkey itself, so move to a later version ElastiCache offers"
                ),
                this.support(AwsEngine.ELASTICACHE_VALKEY, "9.0")
            ),
            () -> assertEquals(List.of(), this.support(AwsEngine.ELASTICACHE_VALKEY, "9"), "9 names the newest 9.x"),
            () -> assertEquals(List.of(), own.findings().getFirst().offences()),
            () -> assertEquals(
                List.of(
                    PLACE + ": Amazon ElastiCache for Valkey 8.2: endoflife.date lists no such version, so its support"
                        + " is unread"
                ),
                own.notes()
            ),
            () -> assertEquals(List.of(PLACE + ": 8.2; run Valkey 9 or later"), own.findings().get(1).offences())
        );
    }

    @Test
    void holdsADatabaseToTheContainerTheRepositoryRuns() {
        this.list(AwsEngine.RDS_POSTGRESQL, "18 2031-02-28");
        this.list(AwsEngine.EKS, "1.37 2027-12-01");
        NamedImage local = new NamedImage("postgres:19-alpine", "compose.yaml:3");
        NamedImage same = new NamedImage("pgvector/pgvector:0.8.1-pg18", "db.sh:2");
        EngineVersionCheck differing = this.check(AwsEngine.RDS_POSTGRESQL, "18.4", local, same);
        assertAll(
            () -> assertEquals(
                List.of("PostgreSQL differs: 19-alpine in compose.yaml:3, 0.8.1-pg18 in db.sh:2, 18.4 in " + PLACE),
                differing.findings().getLast().offences()
            ),
            () -> assertEquals(List.of(PLACE + ": 18.4; name 18"), differing.findings().get(2).offences()),
            () -> assertEquals(
                List.of(), this.check(AwsEngine.RDS_POSTGRESQL, "18", same).findings().getLast().offences()
            ),
            () -> assertEquals(List.of(), this.check(AwsEngine.EKS, "1.37", local).findings().getLast().offences())
        );
    }

    @Test
    void failsWhenAListingCannotBeRead() {
        this.server.serve("/amazon-eks/", "{\"result\": {}}".getBytes(UTF_8));
        this.server.serve("/aws-lambda/", "<html></html>".getBytes(UTF_8));
        assertAll(
            () -> assertThrows(IllegalStateException.class, () -> this.check(AwsEngine.EKS, "1.37")),
            () -> assertThrows(IllegalStateException.class, () -> this.check(AwsEngine.LAMBDA, "java25")),
            () -> assertThrows(IllegalStateException.class, () -> this.check(AwsEngine.RDS_MYSQL, "8.4"))
        );
    }
}
