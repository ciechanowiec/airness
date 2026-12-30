package eu.ciechanowiec.airness.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.eclipse.aether.DefaultSessionData;
import org.eclipse.aether.SessionData;
import org.junit.jupiter.api.Test;

/**
 * Each tool a build runs as a container is recorded once for the whole invocation, whichever goals run it.
 */
class ContainerToolsTest {

    @Test
    void recordsEveryImageTheBuildRanOnce() {
        SessionData data = new DefaultSessionData();
        assertEquals(List.of(), ContainerTools.recorded(data), "a build that ran none records none");
        ContainerTools.ran(data, "koalaman/shellcheck-alpine:v0.12.0@sha256:b");
        ContainerTools.ran(data, "aquasec/trivy:0.77.0@sha256:a");
        ContainerTools.ran(data, "koalaman/shellcheck-alpine:v0.12.0@sha256:b");
        assertEquals(
            List.of("aquasec/trivy:0.77.0@sha256:a", "koalaman/shellcheck-alpine:v0.12.0@sha256:b"),
            ContainerTools.recorded(data)
        );
        assertEquals(List.of(), ContainerTools.recorded(new DefaultSessionData()), "another build starts anew");
    }
}
