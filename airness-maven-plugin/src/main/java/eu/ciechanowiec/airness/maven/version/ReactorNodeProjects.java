package eu.ciechanowiec.airness.maven.version;

import eu.ciechanowiec.airness.maven.node.project.NodeProjects;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import lombok.experimental.UtilityClass;
import org.apache.maven.project.MavenProject;

/**
 * The node projects every module of the build declares, for a goal that reads the repository once.
 */
@UtilityClass
public final class ReactorNodeProjects {

    /**
     * The directory of every node project a module of the reactor declares.
     *
     * @param modules the modules of the reactor
     * @return the directories, each once
     */
    public static List<Path> of(Collection<MavenProject> modules) {
        return modules.stream()
            .flatMap(module -> NodeProjects.of(module.getBasedir().toPath(), declared(module)).projects().stream())
            .map(NodeProjects.NodeProject::directory)
            .distinct()
            .toList();
    }

    private static String declared(MavenProject module) {
        return module.getProperties().getProperty(NodeProjects.PROPERTY, "");
    }
}
