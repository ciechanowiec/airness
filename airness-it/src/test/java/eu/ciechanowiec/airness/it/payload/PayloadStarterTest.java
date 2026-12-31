package eu.ciechanowiec.airness.it.payload;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.StarterApplication;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.parallel.ResourceLock;

// What every starter promises, held to the application made from the payload-cms starter. Its image copies the
// standalone server the build leaves, so the image gate boots it under a SNAPSHOT harness too.
@Tag("payload")
@ResourceLock("payload")
@Timeout(value = StarterApplication.VERIFICATION_MINUTES, unit = TimeUnit.MINUTES)
class PayloadStarterTest {

    @Test
    void airnessNewMakesAnApplicationFromThePayloadCmsStarter() {
        Execution made = PayloadStarterFixtures.application().made();
        assertEquals(0, made.status(), made::toString);
    }

    @Test
    void airnessNewNamesThePayloadCmsApplicationAndWhereItMadeIt() {
        Execution made = PayloadStarterFixtures.application().made();
        assertTrue(made.matches("Made .* in .*/content-site[.]"), made::toString);
    }

    @Test
    void theFirstLockfileOfThePayloadCmsApplicationResolvesTheInstalledHarnessPackage() {
        StarterApplication starter = PayloadStarterFixtures.application();
        assertTrue(starter.lockfileResolves(), starter.made()::toString);
    }

    @Test
    void assetsInitWritesTheManagedFilesOfTheHarnessIntoThePayloadCmsApplication() {
        StarterApplication starter = PayloadStarterFixtures.application();
        assertTrue(starter.holdsTheManagedFiles(), starter.made()::toString);
    }

    @Test
    void airnessNewWritesTheFilesEveryStarterSharesIntoThePayloadCmsApplication() {
        StarterApplication starter = PayloadStarterFixtures.application();
        assertTrue(starter.holdsTheSharedFiles(), starter.made()::toString);
    }

    @Test
    void thePayloadCmsApplicationIsOneCommitWithNothingLeftUncommitted() {
        StarterApplication starter = PayloadStarterFixtures.application();
        assertTrue(starter.isOneCommitWithNothingLeft(), starter::history);
    }

    @Test
    void theFirstCommitOfThePayloadCmsApplicationSaysWhyItWasMade() {
        StarterApplication starter = PayloadStarterFixtures.application();
        assertTrue(starter.firstCommitSaysWhy(), starter::history);
    }

    @Test
    void theApplicationMadeFromThePayloadCmsStarterPassesMvnCleanVerifyPextended() {
        Execution verified = PayloadStarterFixtures.verification();
        assertEquals(0, verified.status(), verified::toString);
    }

    @Test
    void thePayloadCmsApplicationNamesWhatItShipsInsideNextInItsNoticesItsSbomAndItsStandaloneOutput() {
        assertAll(
            Stream.of(
                "target/airness/notices/THIRD-PARTY-NOTICES.txt", "target/bom.json",
                ".next/standalone/THIRD-PARTY-NOTICES.txt"
            ).flatMap(
                file -> Stream.of("pkg:npm/%40vercel/og@", "pkg:npm/busboy[?]carried_by=next%40").map(
                    shipped -> () -> assertTrue(
                        PayloadStarterFixtures.verified().fileMatches(file, shipped), file + " names no " + shipped
                    )
                )
            )
        );
    }

    @Test
    void theNodeGatesRunOnThePayloadCmsApplication() {
        Execution verified = PayloadStarterFixtures.verification();
        assertTrue(verified.matches("Node gate knip in [.] passed"), verified::toString);
    }

    @Test
    void theUpdateReportReadsTheImagesThePayloadCmsApplicationNames() {
        Execution verified = PayloadStarterFixtures.verification();
        assertTrue(
            verified.matches(
                "Version checking asked image registries about [1-9][0-9]* project container image[(]s[)]"
            ),
            verified::toString
        );
    }

    @Test
    void dependencyCheckReadsTheDependenciesOfThePayloadCmsApplication() {
        Execution verified = PayloadStarterFixtures.verification();
        assertTrue(
            verified.matches("dependency-check:[^ ]+:check [(]airness-known-vulnerabilities[)]"), verified::toString
        );
    }

    @Test
    void theBrowserSweepAndTheEndToEndSuitePassOnThePayloadCmsApplication() {
        Execution verified = PayloadStarterFixtures.verification();
        assertTrue(verified.matches("Node gate e2e in [.] passed"), verified::toString);
    }

    @Test
    void theImageOfThePayloadCmsApplicationBootsAgainstEmptyServices() {
        Execution verified = PayloadStarterFixtures.verification();
        assertTrue(verified.matches("Node gate image in [.] passed"), verified::toString);
    }

    @Test
    void theReleaseStopsAtAPlanThatLosesDataUnlessAPersonAcceptedIt() {
        Execution refused = PayloadStarterFixtures.application().losingPlan("payload_plan_refused", "stage:a.b");
        assertEquals(1, refused.status(), refused::toString);
        assertTrue(refused.matches("The plan would delete prod:a[.]b"), refused::toString);
        Execution accepted = PayloadStarterFixtures.application().losingPlan("payload_plan_accepted", "prod:a.b");
        assertEquals(0, accepted.status(), accepted::toString);
        assertTrue(accepted.matches("A person accepted that the plan would delete prod:a[.]b"), accepted::toString);
    }
}
