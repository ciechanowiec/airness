package eu.ciechanowiec.airness.governance.blocklist;

import eu.ciechanowiec.airness.governance.BlocklistFiles;
import eu.ciechanowiec.airness.governance.Refusal;
import eu.ciechanowiec.airness.governance.Repository;
import eu.ciechanowiec.airness.governance.action.AzureDefinitions;
import eu.ciechanowiec.airness.governance.action.AzureImages;
import eu.ciechanowiec.airness.governance.container.NamedImage;
import eu.ciechanowiec.airness.governance.container.ShellImages;
import eu.ciechanowiec.airness.governance.scanner.ScannerInventory;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;

/**
 * Reads the container images the scripts and the pipelines of a repository name: the ones its shell scripts pull, the
 * ones the scripts
 * inside its workflows, composite actions and Azure Pipelines definitions pull, and the ones those definitions run
 * their jobs in.
 */
@UtilityClass
public final class ScriptAndPipelineImages {

    private static final char LINE = ':';

    /**
     * How many shell scripts and Azure Pipelines definitions are read, the workflows left to the caller that reads
     * them for their own images.
     *
     * @param root the working tree root
     * @return the number of files
     */
    static int scanned(Path root) {
        return new ScannerInventory(root).scripts().size() + AzureDefinitions.read(root).files().size();
    }

    /**
     * Every image a script or a pipeline of the repository names.
     *
     * @param root the working tree root
     * @return the references with their locations, in file order within each kind of file
     */
    public static List<NamedImage> in(Path root) {
        return found(root).map(Found::image).toList();
    }

    /**
     * Every such image Airness refuses. An image a command runs rather than pulls may be the one a build left under
     * the moving tag {@code latest}, so it is judged by its name alone.
     *
     * @param root the working tree root
     * @return one line per refused image
     */
    static List<String> refused(Path root) {
        return found(root).flatMap(
            found -> found.refusal().map(refusal -> refusal.at(found.image().location())).stream()
        ).toList();
    }

    private static Stream<Found> found(Path root) {
        List<Path> pipelines = AzureDefinitions.read(root).files();
        Collection<Path> workflows = BlocklistFiles.workflows(root, Repository.trackedFiles(root));
        return Stream.of(
            new ScannerInventory(root).scripts().stream().flatMap(file -> commands(root, file)),
            workflows.stream().flatMap(file -> commands(root, file)),
            pipelines.stream().flatMap(
                file -> AzureImages.in(text(file)).stream()
                    .map(image -> new Found(named(root, file, image.line(), image.value()), true))
            ),
            pipelines.stream().flatMap(file -> commands(root, file))
        ).flatMap(Function.identity());
    }

    private static Stream<Found> commands(Path root, Path file) {
        return ShellImages.in(text(file)).stream().map(
            image -> new Found(named(root, file, image.line(), image.value().reference()), image.value().pulled())
        );
    }

    private static NamedImage named(Path root, Path file, int line, String reference) {
        return new NamedImage(reference, root.relativize(file).toString() + LINE + line);
    }

    private static String text(Path file) {
        return Repository.readText(file).orElse("");
    }

    private record Found(NamedImage image, boolean pulled) {

        Optional<Refusal> refusal() {
            String reference = this.image.reference();
            return this.pulled ? Blocklist.judgeImage(reference) : Blocklist.image(reference);
        }
    }
}
