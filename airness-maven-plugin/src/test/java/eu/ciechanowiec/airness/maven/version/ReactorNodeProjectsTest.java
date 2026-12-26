package eu.ciechanowiec.airness.maven.version;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.maven.node.project.NodeProjects;
import java.nio.file.Path;
import java.util.List;
import org.apache.maven.project.MavenProject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The node projects of every module are read once each, and a module that declares none adds nothing.
 */
class ReactorNodeProjectsTest {

    @Test
    void readsTheProjectsOfEveryModuleOnce(@TempDir Path root) {
        MavenProject web = module(root.resolve("web"));
        web.getProperties().setProperty(NodeProjects.PROPERTY, ".,admin");
        MavenProject parent = module(root);
        parent.getProperties().setProperty(NodeProjects.PROPERTY, "web");
        assertEquals(
            List.of(root.resolve("web"), root.resolve("web/admin")),
            ReactorNodeProjects.of(List.of(web, parent, module(root.resolve("core"))))
        );
    }

    private static MavenProject module(Path directory) {
        MavenProject module = new MavenProject();
        module.setFile(directory.resolve("pom.xml").toFile());
        return module;
    }
}
