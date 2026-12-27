package eu.ciechanowiec.airness.maven.shipped;

import java.io.File;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;
import org.apache.maven.artifact.Artifact;
import org.apache.maven.model.Plugin;
import org.apache.maven.model.PluginExecution;
import org.apache.maven.project.MavenProject;
import org.codehaus.plexus.util.xml.Xpp3Dom;
import org.jspecify.annotations.Nullable;

/**
 * The dependencies a module's shade plugin copies into the archive it builds.
 *
 * <p>The {@code artifactSet} of a shade configuration chooses them: a dependency is copied when the includes are
 * empty or one of them names it, and no exclude names it. Each pattern is read the way the shade plugin reads it,
 * {@code groupId:artifactId}, {@code groupId:artifactId:classifier} or {@code groupId:artifactId:type:classifier},
 * where a missing part matches anything and a part may hold {@code *} and {@code ?} wildcards. Maven has already merged
 * the plugin's own configuration into each execution, so the executions decide, and a module that declares the plugin
 * without an execution is judged by the plugin configuration alone. A dependency counts as copied when any of the
 * configurations copies it, and every dependency does in a module that does not declare the plugin.
 *
 * <p>A dependency the artifact set leaves out can still ship whole: a build copies its archive into the build
 * directory, and an {@code IncludeResourceTransformer} of a shade configuration carries that {@code <file>} into the
 * archive as it is, as a library under the GNU Lesser General Public License must ship.
 */
@UtilityClass
public final class ShadeArtifacts {

    /**
     * The key Maven names the shade plugin by.
     */
    public static final String SHADE = "org.apache.maven.plugins:maven-shade-plugin";

    /**
     * The key Maven names the assembly plugin by.
     */
    static final String ASSEMBLY = "org.apache.maven.plugins:maven-assembly-plugin";

    private static final String ANY = "*";
    private static final String INCLUDE = "org.apache.maven.plugins.shade.resource.IncludeResourceTransformer";
    private static final String JAR = ".jar";
    private static final String SEPARATOR = ":";
    private static final int GROUP_AND_ARTIFACT = 2;
    private static final int WITH_CLASSIFIER = 3;
    private static final int WITH_TYPE = 4;
    // Splits a pattern part around each wildcard, keeping the wildcard as a part of its own.
    private static final Pattern WILDCARD = Pattern.compile("(?=[*?])|(?<=[*?])");

    /**
     * Keeps the dependencies the module's shade plugin copies into its archive.
     *
     * @param module    the module
     * @param artifacts the resolved dependencies
     * @return the dependencies some shade configuration copies, or all of them when the module does not shade
     */
    public static Stream<Artifact> copied(MavenProject module, Stream<Artifact> artifacts) {
        List<Xpp3Dom> configurations = module.getBuildPlugins().stream()
            .filter(plugin -> SHADE.equals(plugin.getKey())).flatMap(ShadeArtifacts::configurations)
            .toList();
        return configurations.isEmpty() ? artifacts
            : artifacts.filter(artifact -> configurations.stream().anyMatch(each -> selects(each, artifact)));
    }

    /**
     * Keeps the dependencies the module's archive ships: those its shade plugin copies, those a shade configuration
     * carries whole as the {@code <file>} of an {@code IncludeResourceTransformer}, whose file name is
     * {@code <artifactId>.jar}, {@code <artifactId>-<version>.jar} or the name of the dependency's own archive, and
     * those the Spring Boot plugin nests.
     *
     * @param module    the module
     * @param artifacts the resolved dependencies
     * @return the dependencies the archive ships, or all of them when neither plugin repackages the module
     */
    static Stream<Artifact> shipped(MavenProject module, Collection<Artifact> artifacts) {
        List<BootSelection> nesting = BootLauncher.selections(module);
        return nesting.isEmpty() ? shaded(module, artifacts).stream() : nested(module, artifacts, nesting);
    }

    // The assembly plugin copies every dependency, whatever Spring Boot leaves out of an archive of its own.
    private static Stream<Artifact> nested(
        MavenProject module, Collection<Artifact> artifacts, List<BootSelection> nesting
    ) {
        Set<String> plugins = module.getBuildPlugins().stream().map(Plugin::getKey).collect(Collectors.toSet());
        Set<Artifact> shaded = plugins.contains(SHADE) ? Set.copyOf(shaded(module, artifacts)) : Set.of();
        return artifacts.stream().filter(
            artifact -> plugins.contains(ASSEMBLY) || shaded.contains(artifact)
                || nesting.stream().anyMatch(each -> each.nests(artifact))
        );
    }

    private static List<Artifact> shaded(MavenProject module, Collection<Artifact> artifacts) {
        Set<Artifact> copied = copied(module, artifacts.stream()).collect(Collectors.toSet());
        Set<String> included = module.getBuildPlugins().stream()
            .filter(plugin -> SHADE.equals(plugin.getKey())).flatMap(ShadeArtifacts::configurations)
            .flatMap(configuration -> children(configuration, "transformers"))
            .flatMap(transformers -> children(transformers, "transformer"))
            .filter(transformer -> INCLUDE.equals(transformer.getAttribute("implementation")))
            .flatMap(transformer -> children(transformer, "file"))
            .flatMap(file -> Optional.ofNullable(file.getValue()).stream()).map(String::strip)
            .map(file -> file.substring(Math.max(file.lastIndexOf('/'), file.lastIndexOf('\\')) + 1))
            .collect(Collectors.toSet());
        return artifacts.stream()
            .filter(artifact -> copied.contains(artifact) || archiveNames(artifact).anyMatch(included::contains))
            .toList();
    }

    private static Stream<String> archiveNames(Artifact artifact) {
        Stream<String> own = Optional.ofNullable(artifact.getFile()).map(File::getName).stream();
        return Stream.concat(
            Stream.of(
                artifact.getArtifactId() + JAR, artifact.getArtifactId() + '-' + artifact.getVersion() + JAR,
                artifact.getArtifactId() + '-' + artifact.getBaseVersion() + JAR
            ), own
        );
    }

    private static Stream<Xpp3Dom> configurations(Plugin plugin) {
        List<PluginExecution> executions = plugin.getExecutions();
        Stream<Optional<Object>> declared = executions.isEmpty()
            ? Stream.of(Optional.ofNullable(plugin.getConfiguration()))
            : executions.stream().map(execution -> Optional.ofNullable(execution.getConfiguration()));
        // An execution that configures nothing copies every dependency, as an empty artifact set does.
        return declared.map(
            configuration -> configuration.filter(Xpp3Dom.class::isInstance).map(Xpp3Dom.class::cast)
                .orElseGet(() -> new Xpp3Dom("configuration"))
        );
    }

    private static boolean selects(Xpp3Dom configuration, Artifact artifact) {
        List<String> includes = patterns(configuration, "includes", "include");
        List<String> excludes = patterns(configuration, "excludes", "exclude");
        return (includes.isEmpty() || includes.stream().anyMatch(pattern -> names(pattern, artifact)))
            && excludes.stream().noneMatch(pattern -> names(pattern, artifact));
    }

    private static List<String> patterns(Xpp3Dom configuration, String list, String entry) {
        return children(configuration, "artifactSet").flatMap(set -> children(set, list))
            .flatMap(values -> children(values, entry))
            .flatMap(value -> Optional.ofNullable(value.getValue()).stream()).map(String::strip)
            .filter(value -> !value.isEmpty()).toList();
    }

    /**
     * Whether a shade artifact pattern names a dependency.
     *
     * @param pattern  the pattern, as an {@code artifactSet} include or exclude writes it
     * @param artifact the dependency
     * @return whether every part the pattern writes matches
     */
    static boolean names(String pattern, Artifact artifact) {
        String[] parts = pattern.split(SEPARATOR, -1);
        String artifactId = parts.length >= GROUP_AND_ARTIFACT ? parts[1] : ANY;
        String type = parts.length >= WITH_TYPE ? parts[2] : ANY;
        String classifier = switch (parts.length) {
            case WITH_CLASSIFIER -> parts[2];
            case WITH_TYPE -> parts[3];
            default -> ANY;
        };
        return matches(parts[0], artifact.getGroupId()) && matches(artifactId, artifact.getArtifactId())
            && matches(type, Optional.ofNullable(artifact.getType()).orElse("jar"))
            && matches(classifier, Optional.ofNullable(artifact.getClassifier()).orElse(""));
    }

    private static boolean matches(String pattern, @Nullable String value) {
        String expression = Stream.of(WILDCARD.split(pattern)).map(
            part -> switch (part) {
                case "*" -> ".*";
                case "?" -> ".";
                default -> Pattern.quote(part);
            }
        ).collect(Collectors.joining());
        return Pattern.compile(expression).matcher(Optional.ofNullable(value).orElse("")).matches();
    }

    private static Stream<Xpp3Dom> children(Xpp3Dom parent, String name) {
        return Stream.of(parent.getChildren(name));
    }
}
