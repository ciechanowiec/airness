package eu.ciechanowiec.airness.it.starters;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.StarterApplication;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.parallel.ResourceLock;

// What every starter promises, held to the application made from the spring-boot starter: the goal names what it made,
// the first lockfile resolves the installed harness, assets-init wrote the managed files, the result is one commit
// with a body and nothing left over, and the application passes Extended verification with the node gates,
// Dependency-Check, the browser sweep and the image gate. It needs Docker, because the application's tests and its
// browser sweep start their own services, the image gate boots the application's image against empty ones, and
// Extended runs its scanners in containers.
@Tag("starters")
@ResourceLock("starters")
@Timeout(value = StarterApplication.VERIFICATION_MINUTES, unit = TimeUnit.MINUTES)
class SpringBootStarterTest {

    @Test
    void airnessNewMakesAnApplicationFromTheSpringBootStarter() {
        Execution made = StarterFixtures.springBoot().made();
        assertEquals(0, made.status(), made::toString);
    }

    @Test
    void airnessNewNamesTheSpringBootApplicationAndWhereItMadeIt() {
        Execution made = StarterFixtures.springBoot().made();
        assertTrue(made.matches("Made .* in .*/task-tracker[.]"), made::toString);
    }

    @Test
    void theFirstLockfileOfTheSpringBootApplicationResolvesTheInstalledHarnessPackage() {
        StarterApplication starter = StarterFixtures.springBoot();
        assertTrue(starter.lockfileResolves(), starter.made()::toString);
    }

    @Test
    void assetsInitWritesTheManagedFilesOfTheHarnessIntoTheSpringBootApplication() {
        StarterApplication starter = StarterFixtures.springBoot();
        assertTrue(starter.holdsTheManagedFiles(), starter.made()::toString);
    }

    @Test
    void airnessNewWritesTheFilesEveryStarterSharesIntoTheSpringBootApplication() {
        StarterApplication starter = StarterFixtures.springBoot();
        assertTrue(starter.holdsTheSharedFiles(), starter.made()::toString);
    }

    @Test
    void theSpringBootApplicationIsOneCommitWithNothingLeftUncommitted() {
        StarterApplication starter = StarterFixtures.springBoot();
        assertTrue(starter.isOneCommitWithNothingLeft(), starter::history);
    }

    @Test
    void theFirstCommitOfTheSpringBootApplicationSaysWhyItWasMade() {
        StarterApplication starter = StarterFixtures.springBoot();
        assertTrue(starter.firstCommitSaysWhy(), starter::history);
    }

    @Test
    void theApplicationMadeFromTheSpringBootStarterPassesMvnCleanVerifyPextended() {
        Execution verified = StarterFixtures.springBootVerification();
        assertEquals(0, verified.status(), verified::toString);
    }

    @Test
    void theNodeGatesRunOnTheSpringBootApplication() {
        Execution verified = StarterFixtures.springBootVerification();
        assertTrue(verified.matches("Node gate knip in [.] passed"), verified::toString);
    }

    // The starters name their services in compose.yaml and in the services wrapper, Keycloak from Quay among them, so
    // the update report reads images from Docker Hub and from another registry.
    @Test
    void theUpdateReportReadsTheImagesTheSpringBootApplicationNames() {
        Execution verified = StarterFixtures.springBootVerification();
        assertTrue(
            verified.matches(
                "Version checking asked image registries about [1-9][0-9]* project container image[(]s[)]"
            ),
            verified::toString
        );
    }

    @Test
    void dependencyCheckReadsTheDependenciesOfTheSpringBootApplication() {
        Execution verified = StarterFixtures.springBootVerification();
        assertTrue(
            verified.matches("dependency-check:[^ ]+:check [(]airness-known-vulnerabilities[)]"), verified::toString
        );
    }

    @Test
    void theNpmPackagesOfTheSpringBootApplicationAreLookedUpBeforeTheBrowserSweep() {
        Execution verified = StarterFixtures.springBootVerification();
        assertTrue(
            verified.before("asks OSV about the npm packages of 1 project", "Node gate e2e in [.] passed"),
            verified::toString
        );
    }

    @Test
    void theBrowserSweepAndTheEndToEndSuitePassOnTheSpringBootApplication() {
        Execution verified = StarterFixtures.springBootVerification();
        assertTrue(verified.matches("Node gate e2e in [.] passed"), verified::toString);
    }

    // The image copies what the build made rather than installing packages, so it is built and booted under a SNAPSHOT
    // harness as well, whose packages no registry a Docker build reaches holds.
    @Test
    void theImageOfTheSpringBootApplicationBootsAgainstEmptyServices() {
        Execution verified = StarterFixtures.springBootVerification();
        assertTrue(verified.matches("Node gate image in [.] passed"), verified::toString);
    }
}
