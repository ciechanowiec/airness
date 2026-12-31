package eu.ciechanowiec.airness.maven.report;

import eu.ciechanowiec.airness.maven.ContainerTools;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;
import org.eclipse.aether.DefaultSessionData;
import org.eclipse.aether.SessionData;

/**
 * The record a build leaves of the images its goals ran.
 */
@UtilityClass
final class RecordedTools {

    static SessionData of(String... images) {
        SessionData data = new DefaultSessionData();
        Stream.of(images).forEach(image -> ContainerTools.ran(data, image));
        return data;
    }
}
