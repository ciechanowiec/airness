package eu.ciechanowiec.airness.maven.java;

import java.util.List;
import java.util.Optional;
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
 */
@UtilityClass
final class ShadeArtifacts {

    private static final String ANY = "*";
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
    static Stream<Artifact> copied(MavenProject module, Stream<Artifact> artifacts) {
        List<Xpp3Dom> configurations = module.getBuildPlugins().stream()
            .filter(plugin -> ShadeFilters.SHADE.equals(plugin.getKey())).flatMap(ShadeArtifacts::configurations)
            .toList();
        return configurations.isEmpty() ? artifacts
            : artifacts.filter(artifact -> configurations.stream().anyMatch(each -> selects(each, artifact)));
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
