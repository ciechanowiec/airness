package eu.ciechanowiec.airness.it.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

// A repository names one version of an image wherever it names it, runs the Java the build tests with in its
// Dockerfile, and starts no database older than Airness requires.
@Tag("repository")
@ResourceLock("repository")
class VersionAgreementTest {

    private static final String VERSION_AGREEMENT = "airness:version-agreement";

    private static final String COMPOSE = """
        services:
          db:
            image: postgres:18-alpine
        """;

    @Test
    void oneVersionEverywherePasses() {
        assertEquals(0, Run.AGREEING.status(), Run.AGREEING::toString);
    }

    @Test
    void theCheckReadTheComposeFileTheScriptAndTheDockerfile() {
        assertTrue(
            Run.AGREEING.matches("Version agreement compared 3 container image reference"), Run.AGREEING::toString
        );
    }

    @Test
    void anotherVersionFails() {
        assertEquals(1, Run.DIFFERING.status(), Run.DIFFERING::toString);
    }

    @Test
    void theDifferenceNamesBothVersionsAndBothPlaces() {
        assertTrue(
            Run.DIFFERING.matches("postgres differs: 18-alpine in compose.yaml:3 .service db., 17-alpine in db.sh:2"),
            Run.DIFFERING::toString
        );
    }

    @Test
    void theOldDatabaseNamesTheMinimum() {
        assertTrue(
            Run.DIFFERING.matches("db.sh:2: postgres:17-alpine; run PostgreSQL 18 or later"), Run.DIFFERING::toString
        );
    }

    @Test
    void theOtherJavaNamesTheOneTheBuildTestsWith() {
        assertTrue(
            Run.DIFFERING.matches("Dockerfile:1: eclipse-temurin:21-jre runs Java 21; run Java 25"),
            Run.DIFFERING::toString
        );
    }

    /**
     * The builds every test reads, run once and in this order when the first test reaches them.
     */
    private static final class Run {

        private static final Consumer CONSUMER = Consumer.copy("version-agreement").write("compose.yaml", COMPOSE)
            .write("db.sh", "#!/bin/sh\ndocker run --rm postgres:18-alpine\n")
            .write("Dockerfile", "FROM eclipse-temurin:25-jre\n");
        private static final Execution AGREEING = CONSUMER.maven("versions_agreeing", VERSION_AGREEMENT);
        private static final Execution DIFFERING = CONSUMER
            .write("db.sh", "#!/bin/sh\ndocker run --rm postgres:17-alpine\n")
            .write("Dockerfile", "FROM eclipse-temurin:21-jre\n").maven("versions_differing", VERSION_AGREEMENT);
    }
}
