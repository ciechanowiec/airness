package eu.ciechanowiec.airness.maven.version;

import eu.ciechanowiec.airness.governance.BlocklistFiles;
import eu.ciechanowiec.airness.governance.Located;
import eu.ciechanowiec.airness.governance.Repository;
import eu.ciechanowiec.airness.governance.action.WorkflowFile;
import eu.ciechanowiec.airness.governance.blocklist.JavaImageLiterals;
import eu.ciechanowiec.airness.governance.blocklist.NodeImageLiterals;
import eu.ciechanowiec.airness.governance.blocklist.ScriptAndPipelineImages;
import eu.ciechanowiec.airness.governance.container.ComposeFile;
import eu.ciechanowiec.airness.governance.container.DockerfileText;
import eu.ciechanowiec.airness.governance.container.NamedImage;
import eu.ciechanowiec.airness.governance.java.JavaSources;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;

/**
 * Reads every container image the repository names, with where it names it, through the readers the blocklist
 * judges the same images with: the Dockerfiles, compose files, workflows, shell scripts and Azure Pipelines definitions
 * of the working tree, the Testcontainers references of the Java sources, and the images the services wrapper of each
 * node project starts.
 *
 * <p>The files that belong to no module are read once for the whole repository. The Java sources and the node
 * projects are read for every module of the reactor, since the report runs once for the whole build.
 */
@UtilityClass
public final class ProjectImages {

    private static final Set<String> SCRIPTS = Set.of(".ts", ".mts", ".cts", ".js", ".mjs", ".cjs");
    private static final List<String> RESOLVED = List.of("", ".ts", ".mts", ".js", "/index.ts", "/index.js");
    private static final String COMPILED = ".js";
    private static final String SOURCE = ".ts";
    private static final char LINE = ':';

    /**
     * Every image the repository names.
     *
     * @param root         the working tree root
     * @param sourceRoots  the Java source directories of every module, main and test alike
     * @param nodeProjects the directory of every node project a module declares
     * @return the references with their locations, the same reference once for every place that names it
     */
    public static List<NamedImage> from(Path root, Collection<Path> sourceRoots, Collection<Path> nodeProjects) {
        Path real = Repository.real(root);
        List<Path> tracked = Repository.trackedFiles(real);
        return Stream.of(
            inDockerfiles(real).stream(),
            BlocklistFiles.composeFiles(tracked).stream().flatMap(file -> compose(real, file)),
            BlocklistFiles.workflows(real, tracked).stream()
                .flatMap(file -> named(real, file, WorkflowFile.images(text(file)))),
            ScriptAndPipelineImages.in(real).stream(),
            JavaSources.under(real, sourceRoots).stream()
                .flatMap(file -> named(real, file, JavaImageLiterals.in(text(file)))),
            scripts(tracked, nodeProjects).stream()
                .flatMap(file -> named(real, file, NodeImageLiterals.in(text(file), sibling(file))))
        ).flatMap(Function.identity()).toList();
    }

    /**
     * Every image the Dockerfiles of the repository name.
     *
     * @param root the working tree root
     * @return the references with their locations
     */
    public static List<NamedImage> inDockerfiles(Path root) {
        Path real = Repository.real(root);
        return BlocklistFiles.dockerfiles(Repository.trackedFiles(real)).stream()
            .flatMap(file -> named(real, file, DockerfileText.images(text(file))))
            .toList();
    }

    private static Stream<NamedImage> compose(Path root, Path file) {
        String relative = relative(root, file);
        return ComposeFile.images(text(file)).stream().map(
            image -> new NamedImage(
                image.value().image(),
                "%s:%d (service %s)".formatted(relative, image.line(), image.value().service())
            )
        );
    }

    private static Stream<NamedImage> named(Path root, Path file, List<Located<String>> images) {
        String relative = relative(root, file);
        return images.stream().map(image -> new NamedImage(image.value(), relative + LINE + image.line()));
    }

    // The scripts of the node projects. The committable files leave out what an install puts under the directory the
    // project ignores.
    private static List<Path> scripts(Collection<Path> tracked, Collection<Path> nodeProjects) {
        List<Path> projects = nodeProjects.stream().map(Repository::real).toList();
        return tracked.stream()
            .filter(file -> projects.stream().anyMatch(file::startsWith))
            .filter(file -> SCRIPTS.stream().anyMatch(file.getFileName().toString()::endsWith))
            .toList();
    }

    // A module a script imports by a relative specifier, which a TypeScript source may write with the extension of
    // the file it compiles to, or with none.
    private static Function<String, Optional<String>> sibling(Path file) {
        return specifier -> Stream.concat(
            RESOLVED.stream().map(suffix -> specifier + suffix),
            Stream.of(specifier).filter(written -> written.endsWith(COMPILED))
                .map(written -> written.substring(0, written.length() - COMPILED.length()) + SOURCE)
        ).map(file::resolveSibling)
            .map(Path::normalize)
            .map(Repository::readText)
            .flatMap(Optional::stream)
            .findFirst();
    }

    private static String relative(Path root, Path file) {
        return root.relativize(file).toString();
    }

    private static String text(Path file) {
        return Repository.readText(file).orElse("");
    }
}
