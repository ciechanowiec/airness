package eu.ciechanowiec.airness.it.analysis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

// Maven hands a child its parent's description, address, licenses, developers and source control, and the chain above
// a consumer ends in the Airness aggregator, so a consumer states each of them itself. Each case plants one departure
// in a copy of the template consumer, whose own metadata passes, and reads the refusal validate prints.
@Tag("analysis")
@ResourceLock("analysis")
class RootProjectMetadataTest {

    @Test
    void aRootPomThatInheritsItsLicensesFails() {
        assertEquals(1, Run.MISSING.status(), Run.MISSING::toString);
    }

    @Test
    void aRootPomThatInheritsItsLicensesFailsNamingTheValue() {
        assertTrue(Run.MISSING.matches("<licenses> is not declared"), Run.MISSING::toString);
    }

    @Test
    void theUnlicenseIsRefusedForTheProject() {
        assertEquals(1, Run.UNLICENSE.status(), Run.UNLICENSE::toString);
    }

    @Test
    void theUnlicenseIsRefusedForTheProjectNamingTheValue() {
        assertTrue(Run.UNLICENSE.matches("Unlicense places the code in the public domain"), Run.UNLICENSE::toString);
    }

    @Test
    void anAddressThatIsNotHttpsIsRefused() {
        assertEquals(1, Run.ADDRESS.status(), Run.ADDRESS::toString);
    }

    @Test
    void anAddressThatIsNotHttpsIsRefusedNamingTheValue() {
        assertTrue(
            Run.ADDRESS.matches("url http://git[.]example[.]invalid/consumer is not an https address"),
            Run.ADDRESS::toString
        );
    }

    @Test
    void anInceptionYearInTheFutureIsRefused() {
        assertEquals(1, Run.INCEPTION.status(), Run.INCEPTION::toString);
    }

    @Test
    void anInceptionYearInTheFutureIsRefusedNamingTheValue() {
        assertTrue(Run.INCEPTION.matches("inceptionYear 2999 is after this year"), Run.INCEPTION::toString);
    }

    @Test
    void aDescriptionCopiedFromAirnessIsRefused() {
        assertEquals(1, Run.COPIED.status(), Run.COPIED::toString);
    }

    @Test
    void aDescriptionCopiedFromAirnessIsRefusedNamingTheValue() {
        assertTrue(Run.COPIED.matches("<description> repeats Airness's own"), Run.COPIED::toString);
    }

    @Test
    void aGroupUnderAnExampleDomainIsRefused() {
        assertEquals(1, Run.EXAMPLE_GROUP.status(), Run.EXAMPLE_GROUP::toString);
    }

    @Test
    void aGroupUnderAnExampleDomainIsRefusedNamingTheValue() {
        assertTrue(
            Run.EXAMPLE_GROUP.matches("groupId com[.]example[.]shop names an example domain"),
            Run.EXAMPLE_GROUP::toString
        );
    }

    @Test
    void proprietaryCodeWithoutAnOwnerIsRefused() {
        assertEquals(1, Run.UNOWNED.status(), Run.UNOWNED::toString);
        assertTrue(
            Run.UNOWNED.matches("<organization> is not declared beside LicenseRef-Proprietary"), Run.UNOWNED::toString
        );
    }

    @Test
    void aPackagingWhoseArchiveNoCheckReadsIsRefused() {
        assertEquals(1, Run.WAR.status(), Run.WAR::toString);
        assertTrue(
            Run.WAR.matches("<packaging>war</packaging> builds an archive no check reads"), Run.WAR::toString
        );
    }

    @Test
    void aVersionThatIsNotMajorMinorPatchIsRefused() {
        assertEquals(1, Run.VERSION.status(), Run.VERSION::toString);
    }

    @Test
    void aVersionThatIsNotMajorMinorPatchIsRefusedNamingTheValue() {
        assertTrue(Run.VERSION.matches("version 9[.]4 is not major[.]minor[.]patch"), Run.VERSION::toString);
    }

    /**
     * The builds every test reads, one validate per planted departure, run once, when the first test reaches them.
     */
    private static final class Run {

        private static final Execution MISSING = refused(
            "metadata-missing", "metadata_missing", "(?s)\n    <licenses>.*?</licenses>\n", ""
        );
        private static final Execution UNLICENSE = refused(
            "metadata-unlicense", "metadata_unlicense", "LicenseRef-Proprietary", "Unlicense"
        );
        private static final Execution ADDRESS = refused(
            "metadata-address",
            "metadata_address",
            "<url>https://git[.]example[.]invalid/consumer</url>",
            "<url>http://git.example.invalid/consumer</url>"
        );
        private static final Execution INCEPTION = refused(
            "metadata-inception",
            "metadata_inception",
            "<inceptionYear>2026</inceptionYear>",
            "<inceptionYear>2999</inceptionYear>"
        );
        private static final Execution COPIED = refused(
            "metadata-copied",
            "metadata_copied",
            "<description>[^<]*</description>",
            "<description>The reusable Java build and repository governance harness</description>"
        );
        private static final Execution EXAMPLE_GROUP = refused(
            "metadata-example-group",
            "metadata_example_group",
            "<groupId>org[.]sample</groupId>",
            "<groupId>com.example.shop</groupId>"
        );
        private static final Execution VERSION = refused(
            "metadata-version", "metadata_version", "<version>9[.]4[.]2</version>", "<version>9.4</version>"
        );
        private static final Execution UNOWNED = refused(
            "metadata-unowned", "metadata_unowned", "(?s)\n    <organization>.*?</organization>\n", ""
        );
        private static final Execution WAR = refused(
            "metadata-war", "metadata_war", "(<version>9[.]4[.]2</version>)", "<version>9.4.2</version>\n"
                + "    <packaging>war</packaging>"
        );

        // Plants one change in a copy of the template consumer and validates it.
        private static Execution refused(String name, String id, String planted, String replacement) {
            Pattern departure = Pattern.compile(planted);
            String replaced = Matcher.quoteReplacement(replacement);
            return Consumer.copy(name).edit("pom.xml", pom -> departure.matcher(pom).replaceFirst(replaced))
                .maven(id, "validate");
        }
    }
}
