package eu.ciechanowiec.airness.it.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

/**
 * The licence check reads what a pom says about itself, and none of these five says anything: the MongoDB driver is
 * Apache 2.0, and an image, a workflow distribution, and a Testcontainers literal have no pom at all. The goal is
 * invoked directly, so the test source need not compile.
 */
@Tag("maven")
@ResourceLock("maven")
class BlocklistTest {

    private static final String GOAL = "airness:blocklist";
    private static final String REPORT_ONLY = "-Dairness.enforce=false";

    private static final String DEPENDENCY = """
          <dependencies>
            <dependency>
              <groupId>org.mongodb</groupId>
              <artifactId>mongodb-driver-sync</artifactId>
              <version>5.3.0</version>
              <scope>test</scope>
            </dependency>
          </dependencies>
        """;

    private static final String DOCKERFILE = """
        FROM redis:7.4.1
        """;

    private static final String COMPOSE = """
        services:
          store:
            image: mongo:7.0.14
        """;

    private static final String WORKFLOW = """
        jobs:
          build:
            steps:
              - uses: actions/setup-java@v4
                with:
                  distribution: oracle
        """;

    private static final String IMAGE_TEST = """
        package org.sample;

        import org.testcontainers.utility.DockerImageName;

        final class ImageTest {

            static final DockerImageName STORE = DockerImageName.parse("mongo:7");

            private static final String CACHE_IMAGE = "redis:7.4.1";

            static final DockerImageName CACHE = DockerImageName.parse(CACHE_IMAGE);
        }
        """;

    private static final String OPEN_DOCKERFILE = """
        FROM postgres
        """;

    @Test
    void refusedSoftwareReportsWithoutFailing() {
        assertEquals(0, Run.REPORT.status(), Run.REPORT::toString);
    }

    @Test
    void theDeclaredDriverIsNamedWhereItIsWritten() {
        assertTrue(
            Run.REPORT.matches("pom[.]xml: org[.]mongodb:mongodb-driver-sync:5[.]3[.]0 - the MongoDB server is SSPL"),
            Run.REPORT::toString
        );
    }

    @Test
    void theResolvedDriverCoreIsNamedInTheResolvedSet() {
        assertTrue(
            Run.REPORT.matches("pom[.]xml [(]resolved set[)]: org[.]mongodb:mongodb-driver-core:5[.]3[.]0"),
            Run.REPORT::toString
        );
    }

    @Test
    void theDockerfileImageIsNamedByLine() {
        assertTrue(Run.REPORT.matches("Dockerfile:1: redis:7[.]4[.]1 - Redis 7[.]4 onward"), Run.REPORT::toString);
    }

    @Test
    void theComposeImageIsNamedWithItsService() {
        assertTrue(Run.REPORT.matches("compose[.]yaml:3 [(]service store[)]: mongo:7[.]0[.]14"), Run.REPORT::toString);
    }

    @Test
    void theWorkflowDistributionIsNamed() {
        assertTrue(Run.REPORT.matches("build[.]yml:6: oracle - Oracle JDK"), Run.REPORT::toString);
    }

    @Test
    void theTestcontainersLiteralIsNamedByLine() {
        assertTrue(
            Run.REPORT.matches("ImageTest[.]java:7: mongo:7 - the MongoDB server is SSPL"),
            Run.REPORT::toString
        );
    }

    @Test
    void anImageAConstantOfTheSameSourceHoldsIsReadToo() {
        assertTrue(
            Run.REPORT.matches("ImageTest[.]java:11: redis:7[.]4[.]1 - Redis 7[.]4 onward"),
            Run.REPORT::toString
        );
    }

    @Test
    void everyRefusalNamesAReplacement() {
        assertTrue(Run.REPORT.matches("use PostgreSQL through spring-boot-starter-data-jpa"), Run.REPORT::toString);
    }

    @Test
    void refusedSoftwareFailsEnforcement() {
        assertEquals(1, Run.ENFORCEMENT.status(), Run.ENFORCEMENT::toString);
    }

    @Test
    void enforcementFailsOnTheRefusedDriver() {
        assertTrue(
            Run.ENFORCEMENT.matches("mongodb-driver-sync:5[.]3[.]0 - the MongoDB server is SSPL"),
            Run.ENFORCEMENT::toString
        );
    }

    @Test
    void anOpenImageNothingPinsReportsWithoutFailing() {
        assertEquals(0, Run.UNPINNED.status(), Run.UNPINNED::toString);
    }

    @Test
    void theMissingPinIsNamed() {
        assertTrue(
            Run.UNPINNED.matches("Dockerfile:1: postgres - nothing pins what this pulls"),
            Run.UNPINNED::toString
        );
    }

    /**
     * The builds every test reads, run once, when the first test reaches them.
     */
    private static final class Run {

        private static final Consumer CONSUMER = Consumer.copy("blocklist-consumer")
            .edit("pom.xml", pom -> pom.replace("</project>", "\n" + DEPENDENCY + "</project>"))
            .write("Dockerfile", DOCKERFILE)
            .write("compose.yaml", COMPOSE)
            .write(".github/workflows/build.yml", WORKFLOW)
            .write("src/test/java/org/sample/ImageTest.java", IMAGE_TEST);
        private static final Execution REPORT = CONSUMER.maven("blocklist_report_only", GOAL, REPORT_ONLY);
        private static final Execution ENFORCEMENT = CONSUMER.maven("blocklist_enforcement", GOAL);
        private static final Execution UNPINNED = Consumer.copy("blocklist-unpinned")
            .write("Dockerfile", OPEN_DOCKERFILE)
            .maven("blocklist_unpinned", GOAL, REPORT_ONLY);
    }
}
