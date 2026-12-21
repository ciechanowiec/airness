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

@Tag("analysis")
@ResourceLock("analysis")
class BuildPracticesTest {

    @Test
    void aPomElementOutOfOrderFailsValidation() {
        assertEquals(1, Run.OUT_OF_ORDER.status(), Run.OUT_OF_ORDER::toString);
    }

    @Test
    void theFindingNamesBothElements() {
        assertTrue(Run.OUT_OF_ORDER.matches("url is written after properties"), Run.OUT_OF_ORDER::toString);
    }

    @Test
    void theTemplateConsumerPassesValidation() {
        assertEquals(0, Run.CLEAN.status(), Run.CLEAN::toString);
    }

    /**
     * The builds every test reads, run once, when the first test reaches them.
     */
    private static final class Run {

        private static final Pattern PROJECT_URL = Pattern.compile("\n {4}(<url>[^<\n]*</url>)");
        private static final Execution OUT_OF_ORDER = Consumer.copy("build-practices")
            .edit("pom.xml", Run::urlAfterProperties).maven("build_practices", "validate");
        private static final Execution CLEAN = Consumer.copy("build-practices-clean")
            .maven("build_practices_clean", "validate");

        // The template states its own url, so the case moves that url below the properties rather than add a second.
        private static String urlAfterProperties(String pom) {
            Matcher url = PROJECT_URL.matcher(pom);
            if (!url.find()) {
                throw new IllegalArgumentException("no project url to move");
            }
            String removed = pom.substring(0, url.start()) + pom.substring(url.end());
            return removed.replaceFirst(
                "( {4}</properties>\n)", "$1" + Matcher.quoteReplacement("\n    " + url.group(1) + "\n")
            );
        }
    }
}
