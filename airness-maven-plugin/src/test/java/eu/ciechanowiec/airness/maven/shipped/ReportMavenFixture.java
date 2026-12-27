package eu.ciechanowiec.airness.maven.shipped;

import java.nio.file.Path;
import java.util.List;
import lombok.SneakyThrows;
import org.apache.maven.plugin.logging.Log;
import org.apache.maven.project.DefaultProjectBuildingRequest;
import org.apache.maven.project.ProjectBuilder;
import org.apache.maven.project.ProjectBuildingRequest;
import org.codehaus.plexus.DefaultContainerConfiguration;
import org.codehaus.plexus.DefaultPlexusContainer;
import org.codehaus.plexus.PlexusConstants;
import org.eclipse.aether.RepositorySystem;
import org.eclipse.aether.RepositorySystemSession.CloseableSession;

/**
 * A real Maven container and offline resolver over a private local repository.
 */
public final class ReportMavenFixture implements AutoCloseable {

    private final DefaultPlexusContainer container;
    private final CloseableSession resolver;
    private final RepositorySystem system;

    @SneakyThrows
    public ReportMavenFixture(Path directory) {
        this.container = new DefaultPlexusContainer(
            new DefaultContainerConfiguration()
                .setClassPathScanning(PlexusConstants.SCANNING_INDEX).setAutoWiring(true)
        );
        this.system = this.container.lookup(RepositorySystem.class);
        this.resolver = this.system.createSessionBuilder().setOffline(true)
            .withLocalRepositoryBaseDirectories(directory.resolve("repository")).build();
    }

    public ProjectBuildingRequest request() {
        return new DefaultProjectBuildingRequest().setRepositorySession(this.resolver);
    }

    @SneakyThrows
    public ProjectBuilder builder() {
        return this.container.lookup(ProjectBuilder.class);
    }

    ComponentSources sources(Log log) {
        return new ComponentSources(this.system, this.resolver, List.of(), log);
    }

    @Override
    public void close() {
        this.resolver.close();
        this.system.close();
        this.container.dispose();
    }
}
