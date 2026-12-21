package eu.ciechanowiec.airness.it.starters;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.StarterApplication;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

// The goal refuses a request it cannot make: a directory an application already occupies, a package a Java keyword
// breaks, and an application nobody owns, at a repository it cannot reach safely, in the public domain.
@Tag("starters")
@ResourceLock("starters")
class StarterRefusalsTest {

    private static final String GROUP = "-Dairness.groupId=org.sample";

    @Test
    void airnessNewRefusesADirectoryThatIsNotEmpty() {
        assertEquals(1, Run.OCCUPIED.status(), Run.OCCUPIED::toString);
    }

    @Test
    void theRefusalNamesTheOccupiedDirectory() {
        assertTrue(Run.OCCUPIED.matches("task-tracker already exists and is not empty"), Run.OCCUPIED::toString);
    }

    @Test
    void airnessNewRefusesAPackageWithAJavaKeywordInIt() {
        assertEquals(1, Run.KEYWORD.status(), Run.KEYWORD::toString);
    }

    @Test
    void theRefusalNamesThePackage() {
        assertTrue(
            Run.KEYWORD.matches("airness.package is 'org.sample.new', but a part of it is a Java keyword"),
            Run.KEYWORD::toString
        );
    }

    @Test
    void airnessNewRefusesAnApplicationNobodyOwns() {
        assertEquals(1, Run.OWNER.status(), Run.OWNER::toString);
    }

    @Test
    void theRefusalAsksWhoOwnsTheApplication() {
        assertTrue(Run.OWNER.matches("airness[.]organization is not set"), Run.OWNER::toString);
    }

    @Test
    void theRefusalAsksForAnHttpsRepository() {
        assertTrue(
            Run.OWNER.matches(
                "airness[.]url is 'http://git[.]example[.]invalid/owned', but it must be the https address"
            ),
            Run.OWNER::toString
        );
    }

    @Test
    void theRefusalKeepsTheCodeFromThePublicDomain() {
        assertTrue(
            Run.OWNER.matches("airness[.]license is 'Unlicense', but Unlicense places the code in the public domain"),
            Run.OWNER::toString
        );
    }

    /**
     * The refused requests, each run once, when the first test reaches it. The occupied directory is the one the
     * application made from the spring-boot starter holds.
     */
    private static final class Run {

        private static final Execution OCCUPIED = occupied(StarterFixtures.springBoot());
        private static final Execution KEYWORD = StarterApplication.request(
            "starter_keyword", GROUP, "-Dairness.artifactId=new", StarterApplication.ORGANIZATION,
            StarterApplication.URL + "new"
        );
        private static final Execution OWNER = StarterApplication.request(
            "starter_owner", GROUP, "-Dairness.artifactId=owned", "-Dairness.url=http://git.example.invalid/owned",
            "-Dairness.license=Unlicense"
        );

        private static Execution occupied(StarterApplication made) {
            return StarterApplication.request(
                "starter_occupied", GROUP, "-Dairness.artifactId=" + made.artifact(), StarterApplication.ORGANIZATION,
                StarterApplication.URL + made.artifact()
            );
        }
    }
}
