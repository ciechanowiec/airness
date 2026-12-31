package eu.ciechanowiec.airness.maven.report;

import eu.ciechanowiec.airness.Justification;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import org.apache.maven.execution.DefaultMavenExecutionRequest;
import org.apache.maven.execution.DefaultMavenExecutionResult;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.model.Plugin;
import org.apache.maven.plugin.BuildPluginManager;
import org.apache.maven.plugin.MojoExecution;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugin.descriptor.MojoDescriptor;
import org.apache.maven.plugin.descriptor.PluginDescriptor;
import org.apache.maven.project.MavenProject;
import org.codehaus.plexus.classworlds.realm.ClassRealm;
import org.codehaus.plexus.configuration.DefaultPlexusConfiguration;
import org.codehaus.plexus.util.xml.Xpp3Dom;
import org.eclipse.aether.DefaultRepositorySystemSession;
import org.eclipse.aether.RepositorySystemSession;
import org.eclipse.aether.repository.RemoteRepository;

/**
 * A plugin manager whose adocent records what it is asked for and prints a fixed PDF.
 */
final class PrintingPlugins implements BuildPluginManager {

    static final String PDF = "%PDF-1.4 fixture";

    private final String failing;
    private final List<String> goals;
    private final List<String> documents;
    private final List<String> repositories;

    PrintingPlugins() {
        this("");
    }

    /**
     * An adocent whose goal finds errors in the document.
     *
     * @param failing the goal
     */
    PrintingPlugins(String failing) {
        this.failing = failing;
        this.goals = new ArrayList<>();
        this.documents = new ArrayList<>();
        this.repositories = new ArrayList<>();
    }

    List<String> goals() {
        return List.copyOf(this.goals);
    }

    /**
     * The goals that found a Git repository in the directory of the document, in which adocent commits nothing.
     *
     * @return the goals
     */
    List<String> goalsInRepository() {
        return List.copyOf(this.repositories);
    }

    String document() {
        return this.documents.getFirst();
    }

    @SuppressWarnings("deprecation")
    @Justification("Maven 3 offers no other way to make a session outside a running build")
    MavenSession session() {
        MavenSession session = new MavenSession(
            null, new DefaultRepositorySystemSession(_ -> true), new DefaultMavenExecutionRequest(),
            new DefaultMavenExecutionResult()
        );
        session.setCurrentProject(new MavenProject());
        return session;
    }

    @Override
    public PluginDescriptor loadPlugin(
        Plugin plugin, List<RemoteRepository> repositories, RepositorySystemSession session
    ) {
        PluginDescriptor descriptor = new PluginDescriptor();
        Stream.of("init", "lint", "convert").forEach(goal -> add(descriptor, goal));
        return descriptor;
    }

    @SneakyThrows
    private static void add(PluginDescriptor plugin, String goal) {
        plugin.addMojo(mojo(plugin, goal));
    }

    private static MojoDescriptor mojo(PluginDescriptor plugin, String goal) {
        MojoDescriptor mojo = new MojoDescriptor();
        mojo.setPluginDescriptor(plugin);
        mojo.setGoal(goal);
        DefaultPlexusConfiguration configuration = new DefaultPlexusConfiguration("configuration");
        Stream.of("directory", "outputDirectory", "formats", "skipTests")
            .forEach(name -> configuration.addChild(name, "default"));
        mojo.setMojoConfiguration(configuration);
        return mojo;
    }

    @Override
    @SneakyThrows
    public void executeMojo(MavenSession session, MojoExecution execution) {
        Path project = session.getCurrentProject().getBasedir().toPath();
        this.goals.add(execution.getGoal());
        this.documents.add(Files.readString(project.resolve("README.adoc")));
        Stream.of(execution.getGoal()).filter(_ -> Files.isDirectory(project.resolve(".git")))
            .forEach(this.repositories::add);
        if (this.failing.equals(execution.getGoal())) {
            throw new MojoFailureException("adocent found errors in README.adoc");
        }
        Optional.of(execution).filter(goal -> "convert".equals(goal.getGoal())).map(MojoExecution::getConfiguration)
            .map(settings -> settings.getChild("outputDirectory")).map(Xpp3Dom::getValue).map(Path::of)
            .ifPresent(PrintingPlugins::print);
    }

    @SneakyThrows
    private static void print(Path directory) {
        Files.writeString(Files.createDirectories(directory).resolve("README.pdf"), PDF);
    }

    @Override
    public MojoDescriptor getMojoDescriptor(
        Plugin plugin, String goal, List<RemoteRepository> repositories, RepositorySystemSession session
    ) {
        throw new UnsupportedOperationException("The report loads the whole plugin");
    }

    @Override
    public ClassRealm getPluginRealm(MavenSession session, PluginDescriptor plugin) {
        throw new UnsupportedOperationException("The report runs goals alone");
    }
}
