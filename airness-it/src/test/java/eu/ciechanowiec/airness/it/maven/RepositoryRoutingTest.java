package eu.ciechanowiec.airness.it.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.Harness;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("maven")
@ResourceLock("maven")
class RepositoryRoutingTest {

    private static final String VALIDATE = "validate";
    private static final String SKIP_TESTS = "-DskipTests";
    private static final String REPORT_ONLY = "-Dairness.enforce=false";
    private static final String SYNC = "airness:assets-sync";
    private static final String SETTINGS = ".mvn/settings.xml";
    private static final String CONFIG = ".mvn/maven.config";
    private static final String USER_SETTINGS = "user-settings.xml";

    private static final String ALTERNATE_SETTINGS = """
        <settings/>
        """;

    private static final String CREDENTIAL_SETTINGS = """
        <settings><servers><server><id>publication</id><username>publisher</username></server></servers></settings>
        """;

    private static final String MIRROR_SETTINGS = """
        <settings><mirrors><mirror><id>other</id><mirrorOf>central</mirrorOf>
        <url>https://repo.maven.apache.org/maven2/</url></mirror></mirrors></settings>
        """;

    @Test
    void startupPolicyAcceptsAnOrdinaryConsumerWithTestsSkipped() {
        assertEquals(0, Run.SKIPPED.status(), Run.SKIPPED::toString);
    }

    @Test
    void theInheritedPreflightRunsWhenTestsAreSkipped() {
        assertTrue(Run.SKIPPED.matches("repository-policy [(]airness-preflight[)]"), Run.SKIPPED::toString);
    }

    @Test
    void alternateGlobalSettingsFailEvenInBypassModes() {
        assertEquals(1, Run.ALTERNATE.status(), Run.ALTERNATE::toString);
    }

    @Test
    void anAlternateConfigurationNamesTheRepair() {
        assertTrue(Run.ALTERNATE.matches("remove the -gs/--global-settings override"), Run.ALTERNATE::toString);
    }

    @Test
    void userSettingsMayRetainDeploymentCredentials() {
        assertEquals(0, Run.CREDENTIALS.status(), Run.CREDENTIALS::toString);
    }

    @Test
    void aUserMirrorCannotOverrideTheManagedWildcard() {
        assertEquals(1, Run.USER_OVERRIDE.status(), Run.USER_OVERRIDE::toString);
    }

    @Test
    void effectiveSettingsDisagreementIdentifiesMirrorOverrides() {
        assertTrue(
            Run.USER_OVERRIDE.matches("remove mirror overrides from user or alternate settings"),
            Run.USER_OVERRIDE::toString
        );
    }

    @Test
    void startupFilesCannotBeExemptedOrChanged() {
        assertEquals(1, Run.DRIFT.status(), Run.DRIFT::toString);
    }

    @Test
    void changedFilesNameAssetSynchronization() {
        assertTrue(Run.DRIFT.matches("must match Airness"), Run.DRIFT::toString);
    }

    @Test
    void theExplicitRepairRestoresTheStartupSettings() {
        assertEquals(0, Run.REPAIR.status(), Run.REPAIR::toString);
    }

    @Test
    void startupSettingsResolveFromAChildWorkingDirectory() {
        assertEquals(0, Run.CHILD_BUILD.status(), Run.CHILD_BUILD::toString);
    }

    @Test
    void startupSettingsResolveThroughAnExternalFInvocation() {
        assertEquals(0, Run.OUTSIDE.status(), Run.OUTSIDE::toString);
    }

    @Test
    void missingSettingsCanBeRestoredThroughTheExplicitBootstrapCommand() {
        assertEquals(0, Run.RESTORE.status(), Run.RESTORE::toString);
    }

    @Test
    void aNewInvocationReadsTheRepairedStartupSettings() {
        assertEquals(0, Run.RESTORED.status(), Run.RESTORED::toString);
    }

    @Test
    void aGovernedProjectRefusesTheSelfRepositoryLines() {
        assertEquals(1, Run.SELF_ADDITION.status(), Run.SELF_ADDITION::toString);
    }

    @Test
    void theSelfRepositoryLinesNameAssetSynchronization() {
        assertTrue(Run.SELF_ADDITION.matches("[.]mvn/maven[.]config must match Airness"), Run.SELF_ADDITION::toString);
    }

    @Test
    void theExplicitRepairRemovesTheSelfRepositoryLines() {
        assertEquals(0, Run.SELF_REPAIR.status(), Run.SELF_REPAIR::toString);
    }

    @Test
    void aGovernedProjectIsSynchronizedToTheShippedStartupConfigurationAlone() {
        assertEquals(Optional.of(Run.SHIPPED), Run.CONSUMER.read(CONFIG), Run.SELF_REPAIR::toString);
    }

    /**
     * The builds every test reads, in the order each depends on the one before, run once, when the first test
     * reaches them.
     */
    private static final class Run {

        private static final Consumer CONSUMER = Consumer.copy("repository-routing");
        // The scratch directory itself, outside every project, where the shell suite wrote its settings files.
        private static final Consumer SCRATCH = Consumer.empty("");
        private static final Execution SKIPPED = CONSUMER.maven("routing_skipped", VALIDATE, SKIP_TESTS, REPORT_ONLY);
        private static final Execution ALTERNATE = CONSUMER.maven(
            "routing_alternate", VALIDATE, SKIP_TESTS, REPORT_ONLY, "-gs",
            settings("alternate-settings.xml", ALTERNATE_SETTINGS)
        );
        private static final Execution CREDENTIALS = CONSUMER.maven(
            "routing_credentials", VALIDATE, SKIP_TESTS, "-s", settings(USER_SETTINGS, CREDENTIAL_SETTINGS)
        );
        private static final Execution USER_OVERRIDE = CONSUMER.maven(
            "routing_user_override", VALIDATE, SKIP_TESTS, "-s", settings(USER_SETTINGS, MIRROR_SETTINGS)
        );
        private static final Execution DRIFT = CONSUMER.edit(SETTINGS, text -> text + "\n").maven(
            "routing_drift", VALIDATE, SKIP_TESTS, REPORT_ONLY, "-Dairness.assets.unmanaged=.mvn/settings.xml"
        );
        private static final Execution REPAIR = CONSUMER.maven("routing_repair", SYNC);
        private static final Consumer CHILD = Consumer.empty("repository-routing/child")
            .write("pom.xml", CONSUMER.read("pom.xml").orElseThrow());
        private static final Execution CHILD_BUILD = CHILD.maven("routing_child", VALIDATE, SKIP_TESTS);
        private static final Execution OUTSIDE = SCRATCH.maven(
            "routing_outside", "-f", CHILD.directory().resolve("pom.xml").toString(), VALIDATE, SKIP_TESTS
        );
        private static final Execution RESTORE = CONSUMER.delete(SETTINGS)
            .maven("routing_restore", "-gs", "${maven.conf}/settings.xml", SYNC);
        private static final Execution RESTORED = CONSUMER.maven("routing_restored", VALIDATE, SKIP_TESTS);
        // The harness's own tree follows the startup configuration with the lines that give each clone a local
        // Maven repository of its own. A governed project keeps the shared one, so the same lines copied into it
        // are drift.
        private static final String SHIPPED = asset("airness/files/generic/.mvn/maven.config.asset");
        private static final String SELF = asset("airness/self-files/generic/.mvn/maven.config.asset");
        private static final Execution SELF_ADDITION = CONSUMER.edit(CONFIG, config -> config + SELF)
            .maven("routing_self_addition", VALIDATE, SKIP_TESTS, REPORT_ONLY);
        private static final Execution SELF_REPAIR = CONSUMER.maven("routing_self_repair", SYNC);

        private static String settings(String name, String text) {
            return SCRATCH.write(name, text).directory().resolve(name).toString();
        }

        @SneakyThrows
        private static String asset(String entry) {
            String version = Harness.version();
            Path assets = Harness.localRepository().resolve(
                "eu/ciechanowiec/airness-assets/" + version + "/airness-assets-" + version + ".jar"
            );
            try (FileSystem jar = FileSystems.newFileSystem(assets)) {
                return Files.readString(jar.getPath(entry));
            }
        }
    }
}
