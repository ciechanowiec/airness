package eu.ciechanowiec.airness.it.starters;

import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.StarterApplication;
import java.time.Year;
import java.time.ZoneId;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.parallel.ResourceLock;

// What the application made from the spring-boot starter takes from the request: its name, its package, the year, the
// repository and the license, and the coverage floor and the Qodana verdict of its Extended verification. The files
// are read once the verification is over, as the shell read them.
@Tag("starters")
@ResourceLock("starters")
@Timeout(value = StarterApplication.VERIFICATION_MINUTES, unit = TimeUnit.MINUTES)
class SpringBootStarterContentTest {

    private static final String POM = "pom.xml";
    private static final String POM_MISMATCH = "pom.xml did not match";

    @Test
    void airnessNewNamesTheApplicationFromItsArtifact() {
        Execution made = StarterFixtures.springBoot().made();
        assertTrue(made.matches("Made Task Tracker in .*/task-tracker[.]"), made::toString);
    }

    @Test
    void theCodeMovesToThePackageOfTheApplication() {
        assertTrue(
            StarterFixtures.springBootVerified().fileMatches(
                "src/main/java/org/sample/tasktracker/Application.java", "^package org[.]sample[.]tasktracker;"
            ),
            "Application.java did not match"
        );
    }

    @Test
    void theCoverageFloorHoldsForTheApplication() {
        Execution verified = StarterFixtures.springBootVerification();
        assertTrue(verified.matches("All coverage checks have been met"), verified::toString);
    }

    @Test
    void qodanaFindsNoProblemInTheApplication() {
        Execution verified = StarterFixtures.springBootVerification();
        assertTrue(verified.matches("Analysis results: 0 problem detected"), verified::toString);
    }

    @Test
    void theApplicationBeginsInTheYearItIsMade() {
        String year = Year.now(ZoneId.systemDefault()).toString();
        assertTrue(
            StarterFixtures.springBootVerified().fileMatches(POM, "<inceptionYear>" + year + "</inceptionYear>"),
            POM_MISMATCH
        );
    }

    @Test
    void theSourceControlNamesTheRepositoryGiven() {
        assertTrue(
            StarterFixtures.springBootVerified().fileMatches(
                POM, "<connection>scm:git:https://git[.]example[.]invalid/task-tracker[.]git</connection>"
            ),
            POM_MISMATCH
        );
    }

    @Test
    void theApplicationIsProprietaryByDefault() {
        assertTrue(
            StarterFixtures.springBootVerified().fileMatches(POM, "<name>LicenseRef-Proprietary</name>"), POM_MISMATCH
        );
    }

    @Test
    void thePackageJsonRepeatsTheLicense() {
        assertTrue(
            StarterFixtures.springBootVerified().fileMatches(
                "package.json", "\"license\": \"LicenseRef-Proprietary\""
            ),
            "package.json did not match"
        );
    }
}
