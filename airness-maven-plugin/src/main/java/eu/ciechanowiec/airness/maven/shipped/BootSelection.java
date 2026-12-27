package eu.ciechanowiec.airness.maven.shipped;

import java.io.File;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.jar.Attributes;
import java.util.jar.JarFile;
import java.util.jar.Manifest;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import org.apache.maven.artifact.Artifact;
import org.codehaus.plexus.util.xml.Xpp3Dom;

/**
 * The dependencies one {@code repackage} execution of the Spring Boot plugin nests in the archive it builds, chosen the
 * way the plugin chooses them.
 *
 * <p>The plugin leaves out what an application does not run with: an optional dependency, a dependency of system scope,
 * the developer tools, the Docker Compose support, and an archive whose manifest says that it is a starter, an
 * annotation processor or a development tool. Its configuration turns some of these off, and names more dependencies to
 * leave out or the only ones to nest.
 *
 * @param configuration the configuration of the execution
 */
record BootSelection(Xpp3Dom configuration) {

    private static final String JAR_TYPE = "Spring-Boot-Jar-Type";
    private static final Set<String> UNNESTED = Set.of(
        "annotation-processor", "dependencies-starter", "development-tool"
    );

    /**
     * Whether the execution nests a dependency.
     *
     * @param artifact the dependency
     * @return whether no rule of the plugin leaves it out
     */
    boolean nests(Artifact artifact) {
        List<Xpp3Dom> includes = this.patterns("includes", "include");
        boolean chosen = includes.isEmpty() || includes.stream().anyMatch(pattern -> names(pattern, artifact));
        return chosen && Stream.<Predicate<Artifact>>of(this::refused, this::unneeded, BootSelection::typed)
            .noneMatch(rule -> rule.test(artifact));
    }

    private boolean refused(Artifact artifact) {
        List<String> groups = this.value("excludeGroupIds").stream().flatMap(value -> Stream.of(value.split(",")))
            .map(String::strip).toList();
        return groups.contains(artifact.getGroupId())
            || this.patterns("excludes", "exclude").stream().anyMatch(pattern -> names(pattern, artifact));
    }

    private boolean unneeded(Artifact artifact) {
        boolean optional = artifact.isOptional() && !this.enabled("includeOptional", false);
        boolean system = Artifact.SCOPE_SYSTEM.equals(artifact.getScope())
            && !this.enabled("includeSystemScope", false);
        return optional || system || this.developing(artifact);
    }

    private boolean developing(Artifact artifact) {
        String switched = switch (artifact.getArtifactId()) {
            case "spring-boot-devtools" -> "excludeDevtools";
            case "spring-boot-docker-compose" -> "excludeDockerCompose";
            default -> "";
        };
        return BootLauncher.GROUP.equals(artifact.getGroupId()) && !switched.isEmpty() && this.enabled(switched, true);
    }

    // The type the archive's own manifest states, which a sibling the build has not packaged yet does not have.
    @SneakyThrows
    private static boolean typed(Artifact artifact) {
        Optional<File> archive = Optional.ofNullable(artifact.getFile())
            .filter(file -> file.isFile() && file.getName().endsWith(".jar"));
        if (archive.isEmpty()) {
            return false;
        }
        try (JarFile jar = new JarFile(archive.get())) {
            return Optional.ofNullable(jar.getManifest()).map(Manifest::getMainAttributes)
                .map(attributes -> attributes.get(new Attributes.Name(JAR_TYPE))).map(String::valueOf)
                .filter(UNNESTED::contains).isPresent();
        }
    }

    // The group and the artifact match exactly, and the classifier only where the pattern states one.
    private static boolean names(Xpp3Dom pattern, Artifact artifact) {
        boolean coordinate = value(pattern, "groupId").filter(artifact.getGroupId()::equals).isPresent()
            && value(pattern, "artifactId").filter(artifact.getArtifactId()::equals).isPresent();
        return coordinate && value(pattern, "classifier")
            .filter(stated -> !stated.equals(artifact.getClassifier())).isEmpty();
    }

    private List<Xpp3Dom> patterns(String list, String entry) {
        return Stream.of(this.configuration.getChildren(list)).flatMap(set -> Stream.of(set.getChildren(entry)))
            .toList();
    }

    /**
     * Reads a switch of the execution.
     *
     * @param name     the parameter
     * @param fallback its value when the configuration states none
     * @return whether it is on
     */
    boolean enabled(String name, boolean fallback) {
        return this.value(name).map(Boolean::parseBoolean).orElse(fallback);
    }

    private Optional<String> value(String name) {
        return value(this.configuration, name);
    }

    private static Optional<String> value(Xpp3Dom element, String name) {
        return Optional.ofNullable(element.getChild(name)).flatMap(child -> Optional.ofNullable(child.getValue()))
            .map(String::strip).filter(value -> !value.isEmpty() && !value.startsWith("${"));
    }
}
