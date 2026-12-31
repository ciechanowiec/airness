package eu.ciechanowiec.airness.maven.report.software;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.model.Plugin;
import org.apache.maven.plugin.BuildPluginManager;
import org.apache.maven.plugin.MojoExecution;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugin.PluginConfigurationException;
import org.apache.maven.plugin.PluginManagerException;
import org.apache.maven.plugin.descriptor.MojoDescriptor;
import org.apache.maven.plugin.descriptor.PluginDescriptor;
import org.apache.maven.project.MavenProject;
import org.codehaus.plexus.configuration.PlexusConfiguration;
import org.codehaus.plexus.util.xml.Xpp3Dom;

/**
 * Runs the goals of adocent on the writing project of the report, from inside the closing step.
 *
 * <p>The release is the one this version of Airness was tested with, whatever later one a project names for its own
 * documents, because the report has to pass the rules it was written for.
 *
 * @param plugins the plugin manager of the running Maven
 * @param session the session of the build
 * @param release the release of adocent
 */
record AdocentGoals(BuildPluginManager plugins, MavenSession session, String release) {

    private static final String RESOURCE = "/eu/ciechanowiec/airness/software/adocent.properties";

    static AdocentGoals of(BuildPluginManager plugins, MavenSession session) {
        return new AdocentGoals(plugins, session, shipped());
    }

    /**
     * The release of adocent this version of Airness was tested with.
     *
     * @return the version
     */
    static String shipped() {
        Properties properties = new Properties();
        try (
            InputStream stream = Objects.requireNonNull(AdocentGoals.class.getResourceAsStream(RESOURCE), RESOURCE)
        ) {
            properties.load(stream);
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not read " + RESOURCE, exception);
        }
        return Objects.requireNonNull(properties.getProperty("version"), RESOURCE);
    }

    /**
     * The plugin itself.
     *
     * @param release its version
     * @return the plugin
     */
    static Plugin plugin(String release) {
        Plugin plugin = new Plugin();
        plugin.setGroupId("eu.ciechanowiec");
        plugin.setArtifactId("adocent-maven-plugin");
        plugin.setVersion(release);
        return plugin;
    }

    /**
     * Runs a goal.
     *
     * @param goal     the goal
     * @param project  the directory of the writing project
     * @param settings the parameters that differ from the goal's defaults
     * @throws MojoFailureException when adocent found errors in the document
     */
    void run(String goal, Path project, Map<String, String> settings) throws MojoFailureException {
        MavenProject module = new MavenProject();
        module.setFile(project.resolve("pom.xml").toFile());
        module.setPluginArtifactRepositories(this.session.getCurrentProject().getPluginArtifactRepositories());
        MavenSession own = this.session.clone();
        own.setCurrentProject(module);
        MojoDescriptor mojo = this.mojo(goal);
        try {
            this.plugins.executeMojo(own, new MojoExecution(mojo, configured(mojo, settings)));
        } catch (PluginConfigurationException | PluginManagerException | MojoExecutionException exception) {
            throw new IllegalStateException("adocent " + this.release + " could not run its goal " + goal, exception);
        }
    }

    // Maven's own message names the plugin that it couldn't find or read.
    @SneakyThrows
    private MojoDescriptor mojo(String goal) {
        PluginDescriptor descriptor = this.plugins.loadPlugin(
            plugin(this.release), this.session.getCurrentProject().getRemotePluginRepositories(),
            this.session.getRepositorySession()
        );
        return Objects.requireNonNull(descriptor.getMojo(goal), goal);
    }

    // The defaults of the goal, as Maven would hand them over, with the given settings in their place.
    private static Xpp3Dom configured(MojoDescriptor mojo, Map<String, String> settings) {
        Xpp3Dom configuration = new Xpp3Dom("configuration");
        Stream.of(mojo.getMojoConfiguration().getChildren()).map(parameter -> element(parameter, settings))
            .forEach(configuration::addChild);
        return configuration;
    }

    private static Xpp3Dom element(PlexusConfiguration parameter, Map<String, String> settings) {
        Xpp3Dom element = new Xpp3Dom(parameter.getName());
        Stream.of(parameter.getAttributeNames())
            .forEach(attribute -> element.setAttribute(attribute, parameter.getAttribute(attribute)));
        element.setValue(settings.getOrDefault(parameter.getName(), parameter.getValue(null)));
        return element;
    }
}
