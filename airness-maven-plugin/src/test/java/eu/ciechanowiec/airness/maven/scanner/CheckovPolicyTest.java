package eu.ciechanowiec.airness.maven.scanner;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CheckovPolicyTest {

    private static final String REGENERATED = "checkov-policy.tsv";

    @Test
    @SneakyThrows
    void preservesPortableWorkloadsWithoutWeakeningTransportSecurity() {
        String exclusions = CheckovPolicy.exclusions();
        assertTrue(exclusions.contains("CKV_DOCKER_2"));
        assertTrue(exclusions.contains("CKV_GHA_7"));
        assertTrue(exclusions.contains("CKV2_ADO_1"));
        assertFalse(exclusions.contains("CKV2_DOCKER_2,"));
        assertFalse(CheckovPolicy.frameworks().contains("sca_image"));
        assertFalse(CheckovPolicy.frameworks().contains("secrets"));
        assertTrue(
            CheckovScan.arguments("dockerfile").containsAll(List.of("--skip-download", "--config-file", "--framework"))
        );
    }

    @Test
    @SneakyThrows
    void excludesArchitectureMandatesButKeepsExistingFirewallProtections() {
        Set<String> excluded = CheckovPolicy.rows().stream()
            .filter(row -> "exclude".equals(row.get(1)))
            .map(List::getFirst)
            .collect(Collectors.toUnmodifiableSet());
        assertTrue(
            excluded.containsAll(
                Set.of("CKV2_AWS_28", "CKV2_AWS_29", "CKV2_AWS_33", "CKV_AZURE_120", "CKV_AZURE_121", "CKV_AWS_257")
            )
        );
        assertFalse(excluded.contains("CKV_AWS_175"));
        assertFalse(excluded.contains("CKV_AWS_176"));
    }

    @Test
    @SneakyThrows
    void leavesDeploymentDecisionsToTheDeploymentButKeepsTheirSecurityControls() {
        Set<String> excluded = CheckovPolicy.rows().stream()
            .filter(row -> "exclude".equals(row.get(1)))
            .map(List::getFirst)
            .collect(Collectors.toUnmodifiableSet());
        assertTrue(
            excluded.containsAll(
                Set.of(
                    "CKV_AWS_310", "CKV_AWS_374", "CKV_AWS_338", "CKV2_AWS_61", "CKV_AWS_91", "CKV2_AWS_11",
                    "CKV_AWS_336"
                )
            )
        );
        assertFalse(excluded.contains("CKV_K8S_21"));
        assertFalse(excluded.contains("CKV_K8S_22"));
        assertFalse(excluded.contains("CKV_AWS_192"));
        assertFalse(excluded.contains("CKV2_AWS_31"));
        assertFalse(excluded.contains("CKV_AWS_31"));
        assertFalse(excluded.contains("CKV_AWS_26"));
        assertFalse(excluded.contains("CKV_AWS_23"));
    }

    @Test
    void acceptsTheRegistryThePackagedPolicyWasGeneratedFrom(@TempDir Path directory) {
        Path regenerated = directory.resolve(REGENERATED);
        assertDoesNotThrow(() -> CheckovPolicy.verify(listing(), regenerated));
        assertFalse(Files.exists(regenerated));
    }

    @Test
    @SneakyThrows
    void writesThePolicyThatClassifiesARuleThePackagedOneLacks(@TempDir Path directory) {
        Path regenerated = directory.resolve(REGENERATED);
        String listing = listing() + "\n" + rule("CKV_NEW_1", "Ensure the café is closed")
            + "\n" + rule("CKV_NEW_2", "Ensure Deletion Protection is on");
        IOException refusal = assertThrows(IOException.class, () -> CheckovPolicy.verify(listing, regenerated));
        assertTrue(refusal.toString().contains(regenerated.toString()), refusal::toString);
        List<String> written = Files.readAllLines(regenerated);
        assertTrue(
            written.contains("CKV_NEW_1\tenable\tPortable security requirement.\tEnsure the caf? is closed"),
            "a title is written in ASCII"
        );
        assertTrue(
            written.contains(
                "CKV_NEW_2\texclude\tDisposable environments and intentionally replaceable resources remain valid."
                    + "\tEnsure Deletion Protection is on"
            ),
            "a requirement is recognized by what its title demands"
        );
    }

    @Test
    void rejectsARegistryThatLostARuleOrNamesNone(@TempDir Path directory) {
        Path regenerated = directory.resolve(REGENERATED);
        String shorter = listing().lines().skip(1).collect(Collectors.joining("\n"));
        assertThrows(IOException.class, () -> CheckovPolicy.verify(shorter, regenerated));
        assertThrows(IOException.class, () -> CheckovPolicy.verify("", regenerated));
    }

    // The registry listing the packaged policy stands for, as Checkov prints it.
    @SneakyThrows
    private static String listing() {
        return CheckovPolicy.rows().stream().map(row -> rule(row.getFirst(), row.getLast()))
            .collect(Collectors.joining("\n"));
    }

    private static String rule(String identifier, String title) {
        return "| 0 | " + identifier + " | type | resource | " + title + " | framework | link |";
    }

    @Test
    void rejectsMalformedDuplicateAndUnexplainedPolicyEntries() {
        for (
            String policy : List.of(
                "", "CKV_TEST_1\tenable\t\ttitle", "CKV_TEST_1\tunknown\treason\ttitle",
                "CKV_TEST_1\tenable\treason\ttitle\nCKV_TEST_1\tenable\treason\ttitle"
            )
        ) {
            assertThrows(IOException.class, () -> CheckovPolicy.parse(policy), policy);
        }
    }
}
