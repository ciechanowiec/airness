package eu.ciechanowiec.airness.maven.asset;

import eu.ciechanowiec.airness.governance.asset.AssetCatalogue;
import eu.ciechanowiec.airness.governance.asset.AssetSite;
import eu.ciechanowiec.airness.governance.asset.AssetSync;
import eu.ciechanowiec.airness.governance.asset.GeneratedFiles;
import eu.ciechanowiec.airness.maven.node.project.NodeGeneratedArtefacts;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;

/**
 * The files of a repository nobody edits by hand: those a generator writes and the pinned ones the
 * harness places.
 *
 * <p>Which files they are follows the layers of the whole repository, read the way the managed files read them,
 * so a build started inside one member names the files a build started at the root names. The generic layer
 * declares no generated file of its own, and a stack layer adds its files to the plugin classpath.
 */
@UtilityClass
public final class OwnedFiles {

    /**
     * Every file a generator owns: those the stack layers declare, those the {@code airness.generated.files}
     * property names and those each node project lists under {@code airness.generatedArtefacts}.
     *
     * @param root     the repository root
     * @param sites    the directories of the repository, with the layers present in each
     * @param declared the generated files the project declares in the property
     * @return repository-relative paths and globs, layer declarations first
     */
    public static List<String> generated(Path root, Collection<AssetSite> sites, Collection<String> declared) {
        Stream<String> node = NodeGeneratedArtefacts.paths(root, sites).stream();
        List<String> projectDeclared = Stream.concat(declared.stream(), node).toList();
        return new GeneratedFiles(OwnedFiles.class.getClassLoader()).paths(sites, projectDeclared);
    }

    /**
     * Every generated file, and every pinned file the harness places, which it writes from its shipped bytes as a
     * generator writes its output.
     *
     * @param root      the repository root
     * @param sites     the directories of the repository, with the layers present in each
     * @param declared  the generated files the project declares
     * @param unmanaged the managed files the project has taken over
     * @return the repository-relative paths, generated files first
     */
    public static List<String> generatedAndPinned(
        Path root, Collection<AssetSite> sites, Collection<String> declared, Collection<String> unmanaged
    ) {
        AssetCatalogue catalogue = new AssetCatalogue(OwnedFiles.class.getClassLoader());
        return Stream.concat(
            generated(root, sites, declared).stream(),
            new AssetSync(root, catalogue, unmanaged, sites).pinned().stream()
        ).distinct().toList();
    }
}
