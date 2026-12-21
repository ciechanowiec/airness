package eu.ciechanowiec.airness.it.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.ConsumerSteps;
import eu.ciechanowiec.airness.it.Execution;
import java.util.Optional;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("maven")
@ResourceLock("maven")
class LicenseMetadataTest {

    private static final String METADATA = "target/airness/licenses/THIRD-PARTY.properties";
    private static final String METADATA_GOAL = "airness:license-metadata";
    private static final String LICENSE_GOAL = "license:add-third-party";
    private static final String POM = "pom.xml";
    private static final String NEWER = "<version>2.7.2</version>";
    private static final String OLDER = "<groupId>xalan</groupId><artifactId>serializer</artifactId>"
        + "<version>2.7.2</version>";
    private static final String UNKNOWN_LICENSE = "<groupId>org.codehaus.plexus</groupId>"
        + "<artifactId>plexus-classworlds</artifactId><version>1.2-alpha-7</version>";
    private static final String SOURCE_AVAILABLE = "<groupId>org.elasticsearch</groupId>"
        + "<artifactId>elasticsearch</artifactId><version>8.15.0</version>";

    // These fixtures test three artifacts' metadata independently of their runtime transitives.
    private static final String DEPENDENCIES = "<dependencies>"
        + dependency("com.github.jtidy", "jtidy", "1.0.5")
        + dependency("org.codehaus.plexus", "plexus-i18n", "1.0-beta-10")
        + dependency("xalan", "serializer", "2.7.3")
        + "</dependencies>";

    @Test
    void verifiedMetadataAndTheHtmltidyAliasPassTheNativeCheck() {
        assertEquals(0, Run.VERIFIED.status(), Run.VERIFIED::toString);
    }

    @Test
    void plexusIsAssignedItsVerifiedApacheLicense() {
        assertTrue(
            ConsumerSteps.anyLineMatches(
                Run.VERIFIED_METADATA, "^org.codehaus.plexus--plexus-i18n--1.0-beta-10=Apache-2.0$"
            ),
            Run.VERIFIED_METADATA::toString
        );
    }

    @Test
    void serializerIsAssignedItsVerifiedApacheLicense() {
        assertTrue(
            ConsumerSteps.anyLineMatches(Run.VERIFIED_METADATA, "^xalan--serializer--2.7.3=Apache-2.0$"),
            Run.VERIFIED_METADATA::toString
        );
    }

    @Test
    void anOlderReleaseWithItsOwnLicenseNeedsNoCorrection() {
        assertEquals(0, Run.DECLARED.status(), Run.DECLARED::toString);
    }

    @Test
    void aVersionChangeRemovesTheStaleCorrection() {
        assertTrue(
            Run.DECLARED_METADATA.isPresent()
                && !ConsumerSteps.anyLineMatches(Run.DECLARED_METADATA, "xalan--serializer"),
            Run.DECLARED_METADATA::toString
        );
    }

    @Test
    void unknownLicensesStillFailTheNativeCheck() {
        assertEquals(1, Run.UNKNOWN.status(), Run.UNKNOWN::toString);
    }

    @Test
    void theUnknownArtifactIsIdentified() {
        assertTrue(Run.UNKNOWN.matches("plexus-classworlds"), Run.UNKNOWN::toString);
    }

    @Test
    void theCorrectionMechanismDoesNotAdmitSourceAvailableLicenses() {
        assertEquals(1, Run.REFUSED.status(), Run.REFUSED::toString);
    }

    @Test
    void theRefusedLicenseIsIdentified() {
        assertTrue(Run.REFUSED.matches("Elastic License 2.0|Server Side Public License"), Run.REFUSED::toString);
    }

    private static String dependency(String group, String artifact, String version) {
        return "<dependency><groupId>" + group + "</groupId><artifactId>" + artifact + "</artifactId>"
            + "<version>" + version + "</version><scope>test</scope>"
            + "<exclusions><exclusion><groupId>*</groupId><artifactId>*</artifactId></exclusion></exclusions>"
            + "</dependency>";
    }

    /**
     * The builds every test reads, each after its change of the dependencies, and the license metadata each left,
     * run once, when the first test reaches them.
     */
    private static final class Run {

        private static final Consumer CONSUMER = Consumer.copy("license-metadata")
            .edit(POM, pom -> pom.replace("</project>", DEPENDENCIES + "</project>"));
        private static final Execution VERIFIED = CONSUMER.maven("license_verified", METADATA_GOAL, LICENSE_GOAL);
        private static final Optional<String> VERIFIED_METADATA = CONSUMER.read(METADATA);
        private static final Execution DECLARED = CONSUMER.edit(POM, replacing("<version>2.7.3</version>", NEWER))
            .maven("license_declared", METADATA_GOAL, LICENSE_GOAL);
        private static final Optional<String> DECLARED_METADATA = CONSUMER.read(METADATA);
        private static final Execution UNKNOWN = CONSUMER.edit(POM, replacing(OLDER, UNKNOWN_LICENSE))
            .maven("license_unknown", METADATA_GOAL, LICENSE_GOAL);
        private static final Execution REFUSED = CONSUMER.edit(POM, replacing(UNKNOWN_LICENSE, SOURCE_AVAILABLE))
            .maven("license_refused", METADATA_GOAL, LICENSE_GOAL);

        private static UnaryOperator<String> replacing(String literal, String replacement) {
            return pom -> ConsumerSteps.replaceFirst(pom, literal, replacement);
        }
    }
}
