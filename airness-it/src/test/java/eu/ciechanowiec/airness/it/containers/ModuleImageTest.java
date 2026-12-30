package eu.ciechanowiec.airness.it.containers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.ConsumerSteps;
import eu.ciechanowiec.airness.it.Execution;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

// The image of a Java module that holds no node project: no image gate builds it, so the compliance report lists it
// itself, once the module is packaged, by the same pinned scanner, and judges it beside the module's dependencies.
// Report-only mode lets the run finish whatever the scanners say of the fixture's Dockerfile.
@Tag("containers")
@ResourceLock("containers")
class ModuleImageTest {

    private static final String DOCKERFILE = """
        # The archive is built on the host by Maven and only copied here.
        FROM eclipse-temurin:25-jre-alpine@sha256:69c2a26e9894016e274c880fa542956d005b3755f84db765145185e87405bd89
        WORKDIR /application
        COPY target/consumer-9.4.2.jar consumer.jar
        USER 10001:10001
        ENTRYPOINT ["java", "-cp", "consumer.jar", "org.sample.Example"]
        """;

    @Test
    void theComplianceReportListsTheImageOfAJavaModule() {
        assertEquals(0, Run.REPORT.status(), Run.REPORT::toString);
    }

    @Test
    void theSystemPackagesOfTheImageAreListedByThePinnedScanner() {
        assertTrue(
            Run.CONSUMER.fileMatches("target/airness-images/image-Dockerfile.json", "\"purl\" ?: ?\"pkg:apk/alpine/"),
            Run.REPORT::toString
        );
    }

    @Test
    void theReportNamesTheImageBesideTheDependencies() {
        assertTrue(
            ConsumerSteps.anyLineMatches(
                ContainerSteps.firstFile(Run.CONSUMER, "target", "oss-compliance-report-.*[.]html"),
                "Dockerfile, on Alpine"
            ),
            Run.REPORT::toString
        );
    }

    @Test
    void theJavaTheImageRunsIsListedByTheVersionItStates() {
        assertTrue(
            Run.CONSUMER.fileMatches(
                "target/airness-images/image-Dockerfile.json", "Runtime Environment Temurin-25[.0-9]*[+][0-9]+ "
            ),
            Run.REPORT::toString
        );
        assertReports("pkg:generic/openjdk@25[.0-9]*%2B[0-9]+");
        assertReports("<code>GPL-2[.]0-only WITH Classpath-exception-2[.]0</code>");
    }

    @Test
    void theReportNamesTheToolchainsJavaAndMavenByTheirArchives() {
        assertReports("pkg:generic/toolchain/openjdk@25[.0-9]*%2B[0-9]+[?]checksum=sha256:[0-9a-f]{64}");
        assertReports("pkg:generic/toolchain/maven@[0-9.]+[?]checksum=sha256:[0-9a-f]{64}");
    }

    @Test
    void theReportNamesEachToolTheBuildRanAsAContainerByItsDigest() {
        assertReports("pkg:docker/aquasec/trivy@[0-9.]+[?]checksum=sha256:[0-9a-f]{64}");
        assertReports("pkg:docker/hadolint/hadolint@v[0-9.]+[?]checksum=sha256:[0-9a-f]{64}");
        assertReports("<span class=\"chip chip-not-judged\">Not judged</span>");
    }

    @Test
    void theReportKeepsTheRelationOfTheLicensesAnImagePackageDeclares() {
        assertReports("<code>MPL-2[.]0 AND MIT</code>");
        assertReports("expression[^:]*:[^:]*MPL-2[.]0 AND MIT");
    }

    private static void assertReports(String pattern) {
        assertTrue(
            ConsumerSteps.anyLineMatches(
                ContainerSteps.firstFile(Run.CONSUMER, "target", "oss-compliance-report-.*[.]html"), pattern
            ),
            () -> "the report holds no " + pattern + System.lineSeparator() + Run.REPORT
        );
    }

    @Test
    void theReportIsFinalRatherThanADraft() {
        assertFalse(Run.REPORT.matches("Container image not scanned"), Run.REPORT::toString);
    }

    @Test
    void listingTheImageLeavesNoImageItTagged() {
        assertTrue(Run.LEFT.isEmpty(), () -> "images left behind: " + Run.LEFT);
    }

    /**
     * The compliance report of a consumer that ships in an image, in report-only mode, and the images the gate
     * tagged that are left once it is over, run once, when the first test reaches them.
     */
    private static final class Run {

        private static final Consumer CONSUMER = Consumer.copy("module-image").write("Dockerfile", DOCKERFILE)
            .git("add", "Dockerfile")
            .git(
                "commit", "--quiet", "--message", "test(it): ship the consumer in an image", "--message",
                "The image is the one a Java module ships without a node project."
            );
        private static final Execution REPORT = CONSUMER.maven(
            "module_image", "-Pextended", "-Dairness.enforce=false", "airness:compliance-report"
        );
        private static final List<String> LEFT = ContainerSteps.imagesLeft();
    }
}
