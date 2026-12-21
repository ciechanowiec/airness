package eu.ciechanowiec.airness.it.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("maven")
@ResourceLock("maven")
class SuppressionPolicyTest {

    private static final String DOCUMENT = ".airness/dependency-check-suppressions.xml";
    private static final String VALIDATE = "validate";

    private static final String LITERAL_DOCUMENT = """
        <suppressions xmlns="https://jeremylong.github.io/DependencyCheck/dependency-suppression.1.3.xsd">
            <suppress>
                <notes>The affected parser is absent. Added 2026-09-07. \
        Mitigation: Removed with the next upgrade.</notes>
                <packageUrl regex="true">^pkg:maven/org.example/library@.*$</packageUrl>
                <cve>CVE-2020-27225</cve>
            </suppress>
        </suppressions>
        """;

    private static final String BLANKET_DOCUMENT = """
        <suppressions xmlns="https://jeremylong.github.io/DependencyCheck/dependency-suppression.1.3.xsd">
            <suppress>
                <notes>The affected parser is absent. Added 2026-09-07. \
        Mitigation: Removed with the next upgrade.</notes>
                <cve>CVE-2020-27225</cve>
                <vulnerabilityName regex="true">.*</vulnerabilityName>
            </suppress>
        </suppressions>
        """;

    private static final String GROUP_DOCUMENT = """
        <dc:suppressions xmlns:dc="https://jeremylong.github.io/DependencyCheck/dependency-suppression.1.4.xsd">
            <dc:suppressionGroup name="examples">
                <dc:suppress>
                    <dc:notes>The affected parser is absent. Added 2026-09-07. \
        Mitigation: Removed with the next upgrade.</dc:notes>
                    <dc:cve>CVE-2020-27225</dc:cve>
                    <dc:cvssBelow>7</dc:cvssBelow>
                </dc:suppress>
            </dc:suppressionGroup>
        </dc:suppressions>
        """;

    private static final String UNPLANNED_DOCUMENT = """
        <suppressions xmlns="https://jeremylong.github.io/DependencyCheck/dependency-suppression.1.3.xsd">
            <suppress>
                <notes>The affected parser is absent. Added 2026-09-07.</notes>
                <cve>CVE-2020-27225</cve>
            </suppress>
        </suppressions>
        """;

    @Test
    void preflightAcceptsNamedAdvisoriesAndDependencyPatterns() {
        assertEquals(0, Run.LITERAL.status(), Run.LITERAL::toString);
    }

    @Test
    void aDocumentTheScanWouldDownloadIsRefused() {
        assertEquals(1, Run.REMOTE.status(), Run.REMOTE::toString);
    }

    @Test
    void theRefusalNamesTheRemoteEntry() {
        assertTrue(
            Run.REMOTE.matches("names https://example[.]org/suppressions[.]xml, which is a URL"), Run.REMOTE::toString
        );
    }

    @Test
    void aNamedCveCannotHideABlanketException() {
        assertEquals(1, Run.BLANKET.status(), Run.BLANKET::toString);
    }

    @Test
    void theRejectionAsksForLiteralAdvisoryNames() {
        assertTrue(Run.BLANKET.matches("literal advisory"), Run.BLANKET::toString);
    }

    @Test
    void groupsAndPrefixesCannotHideAScoreThreshold() {
        assertEquals(1, Run.GROUP.status(), Run.GROUP::toString);
    }

    @Test
    void theRejectionIdentifiesTheBroadSelector() {
        assertTrue(Run.GROUP.matches("replace cvssBelow"), Run.GROUP::toString);
    }

    @Test
    void anExceptionWithoutAMitigationPlanIsRefused() {
        assertEquals(1, Run.UNPLANNED.status(), Run.UNPLANNED::toString);
    }

    @Test
    void theRejectionAsksForTheMitigationPlan() {
        assertTrue(Run.UNPLANNED.matches("state a mitigation plan"), Run.UNPLANNED::toString);
    }

    /**
     * The builds every test reads, each after its change of the suppression document, run once, when the first test
     * reaches them.
     */
    private static final class Run {

        private static final Consumer CONSUMER = Consumer.copy("suppression-policy")
            .write(DOCUMENT, LITERAL_DOCUMENT);
        private static final Execution LITERAL = CONSUMER.maven("suppression_literal", VALIDATE);
        private static final Execution REMOTE = CONSUMER.maven(
            "suppression_remote", VALIDATE, "-Dairness.dependency-check.suppression.file="
                + CONSUMER.directory().resolve(DOCUMENT) + ",https://example.org/suppressions.xml"
        );
        private static final Execution BLANKET = CONSUMER.write(DOCUMENT, BLANKET_DOCUMENT)
            .maven("suppression_blanket", VALIDATE);
        private static final Execution GROUP = CONSUMER.write(DOCUMENT, GROUP_DOCUMENT)
            .maven("suppression_group", VALIDATE);
        private static final Execution UNPLANNED = CONSUMER.write(DOCUMENT, UNPLANNED_DOCUMENT)
            .maven("suppression_unplanned", VALIDATE);
    }
}
