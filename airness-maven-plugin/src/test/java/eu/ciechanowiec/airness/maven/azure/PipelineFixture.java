package eu.ciechanowiec.airness.maven.azure;

import java.io.StringReader;
import lombok.experimental.UtilityClass;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.nodes.Node;

/**
 * Reads a definition written in a test the way the goal reads one from the repository.
 */
@UtilityClass
final class PipelineFixture {

    static Node document(String yaml) {
        return new Yaml(new SafeConstructor(new LoaderOptions())).compose(new StringReader(yaml));
    }
}
