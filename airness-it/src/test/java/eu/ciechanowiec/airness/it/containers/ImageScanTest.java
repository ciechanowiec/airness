package eu.ciechanowiec.airness.it.containers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Execution;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

// What the image gate finds in an application that boots and answers: known mistakes, and what it gives away.
@Tag("containers")
@ResourceLock("containers")
class ImageScanTest {

    private static final String SCANNED = "image_scanned";
    private static final String LEAKED = "image_leaked";

    @Test
    void anImageThatServesItsGitRepositoryFails() {
        Execution run = ImageFixtures.execution(SCANNED);
        assertEquals(1, run.status(), run::toString);
    }

    @Test
    void theScanNamesTheTemplateTheAddressAndTheExemption() {
        Execution run = ImageFixtures.execution(SCANNED);
        assertTrue(
            run.matches(
                "git-config matched http://127[.]0[.]0[.]1:3000/[.]git/config: .*\"git-config /[.]git/config\" }"
                    + " under airness[.]scanExemptions"
            ),
            run::toString
        );
    }

    @Test
    void aScannedImageLeavesNoImageBehind() {
        assertEquals(List.of(), ImageFixtures.imagesLeftAfter(SCANNED));
    }

    @Test
    void aMatchTheProjectExemptsWithAReasonPasses() {
        Execution run = ImageFixtures.execution("image_exempted");
        assertEquals(0, run.status(), run::toString);
    }

    @Test
    void anImageThatGivesAwayItsSourcesAndItsFailuresFails() {
        Execution run = ImageFixtures.execution(LEAKED);
        assertEquals(1, run.status(), run::toString);
    }

    @Test
    void theGateNamesTheSourceMap() {
        Execution run = ImageFixtures.execution(LEAKED);
        assertTrue(
            run.matches("1 script[(]s[)] of the page serve their source map, such as /app[.]js[.]map"), run::toString
        );
    }

    @Test
    void theGateNamesTheMalformedRequestAnsweredWithAStackTrace() {
        Execution run = ImageFixtures.execution(LEAKED);
        assertTrue(run.matches("a POST of a truncated JSON body is answered 500 with a stack trace"), run::toString);
    }

    @Test
    void theGateNamesTheMalformedRequestAnsweredAsAFailure() {
        Execution run = ImageFixtures.execution(LEAKED);
        assertTrue(
            run.matches("a PUT of a form with a broken escape is answered 500, as a failure of the application"),
            run::toString
        );
    }
}
