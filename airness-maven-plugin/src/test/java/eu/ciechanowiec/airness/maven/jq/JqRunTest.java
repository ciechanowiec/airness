package eu.ciechanowiec.airness.maven.jq;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.eclipse.aether.DefaultSessionData;
import org.eclipse.aether.SessionData;
import org.junit.jupiter.api.Test;

/**
 * A build that ran jq is told from one that had no jq file to run it on.
 */
class JqRunTest {

    @Test
    void tellsABuildThatRanJqFromOneThatDidNot() {
        SessionData data = new DefaultSessionData();
        assertFalse(JqRun.recorded(data), "a build that ran none records none");
        JqRun.ran(data);
        assertTrue(JqRun.recorded(data));
        assertFalse(JqRun.recorded(new DefaultSessionData()), "another build starts anew");
    }
}
