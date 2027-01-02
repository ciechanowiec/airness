package eu.ciechanowiec.airness.maven.report;

import eu.ciechanowiec.airness.governance.Repository;
import eu.ciechanowiec.airness.governance.report.ReportSource;
import eu.ciechanowiec.airness.governance.software.AsciiDocText;
import eu.ciechanowiec.airness.maven.image.ImageEvidence;
import eu.ciechanowiec.airness.maven.image.ImageSource;
import eu.ciechanowiec.airness.maven.image.ModuleImages;
import eu.ciechanowiec.airness.maven.npm.NpmEvidence;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;
import org.apache.maven.project.MavenProject;

/**
 * The images a project ships whose packages nobody listed, because the {@code image} gate of a node project
 * refused them, or the closing step never reached them. Without a word about them the report would look as if there
 * were
 * none.
 */
@UtilityClass
final class UnlistedImages {

    private static final AsciiDocText TEXT = new AsciiDocText();
    private static final String DEVELOPMENT = ".devcontainer";

    /**
     * Why the report can't be a final one on account of such images.
     *
     * @param projects the modules the report covers
     * @return one reason for each Dockerfile whose image isn't listed, in the order of their paths
     */
    static List<String> reasons(Collection<MavenProject> projects) {
        List<NpmEvidence> nodes = projects.stream().flatMap(project -> NpmEvidence.of(project).stream()).toList();
        Set<Path> listed = Stream.concat(
            nodes.stream().map(ImageSource::of), projects.stream().map(ImageSource::of)
        ).flatMap(source -> ImageEvidence.of(source).stream()).flatMap(List::stream)
            .map(image -> Repository.real(image.file())).collect(Collectors.toUnmodifiableSet());
        return Stream.concat(
            nodes.stream().flatMap(node -> shipped(node.directory())),
            projects.stream().flatMap(project -> ModuleImages.dockerfiles(project).stream())
        ).map(Repository::real).filter(file -> !listed.contains(file)).distinct().sorted()
            .map(UnlistedImages::reason).toList();
    }

    /**
     * The Dockerfiles of the images a node project and its workspace members ship, which the {@code image} gate reads
     * alike. The one of the development container builds none.
     *
     * @param directory the directory of the node project
     * @return the files a commit would carry
     */
    static Stream<Path> shipped(Path directory) {
        return Repository.committableFiles(directory).orElse(List.of()).stream()
            .filter(file -> ModuleImages.DOCKERFILE.matcher(String.valueOf(file.getFileName())).matches())
            .filter(file -> !file.resolveSibling("").endsWith(DEVELOPMENT));
    }

    private static String reason(Path file) {
        String path = Repository.rootFrom(file.resolveSibling("")).relativize(file).toString().replace('\\', '/');
        return "The components of the container image that " + TEXT.code(path)
            + " creates are missing, " + ReportSource.UNEXAMINED_IMAGE;
    }
}
