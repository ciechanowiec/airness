package eu.ciechanowiec.airness.maven.report;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.maven.report.software.WritingProject;
import java.util.List;
import java.util.stream.Stream;
import org.apache.maven.model.Plugin;
import org.junit.jupiter.api.Test;

/**
 * The vulnerability scan covers every plugin the build runs, the one the closing step starts itself included.
 */
class PluginInputsMojoTest {

    @Test
    void scansTheReleaseOfAdocentThatRunsBesideTheOneAProjectNames() {
        Plugin later = WritingProject.adocent();
        later.setVersion("99.0.0");
        List<String> scanned = PluginInputsMojo.scanned(Stream.of(later, later.clone())).map(Plugin::getVersion)
            .toList();
        assertEquals(List.of("99.0.0", WritingProject.adocent().getVersion()), scanned);
    }
}
