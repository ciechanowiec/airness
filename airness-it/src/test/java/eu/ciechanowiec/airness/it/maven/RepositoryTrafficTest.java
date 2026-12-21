package eu.ciechanowiec.airness.it.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("maven")
@ResourceLock("maven")
class RepositoryTrafficTest {

    @Test
    void dependencyRepositoriesReceiveNoRequestsDuringCyclonedxResolution() {
        assertEquals(0, Run.TRAFFIC.status(), Run.TRAFFIC::toString);
    }

    /**
     * The check every test reads, which builds the consumer against a local repository it serves, run once, when the
     * first test reaches it.
     */
    private static final class Run {

        private static final Consumer CONSUMER = Consumer.copy("repository-traffic");
        private static final Execution TRAFFIC = CONSUMER.check(
            "repository_traffic", "repository-routing.py", CONSUMER.directory().toString()
        );
    }
}
