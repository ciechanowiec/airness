package eu.ciechanowiec.airness.maven.node.project;

import eu.ciechanowiec.airness.governance.Repository;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileVisitResult;
import java.nio.file.FileVisitor;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import lombok.experimental.UtilityClass;
import org.jspecify.annotations.Nullable;

/**
 * Every {@code package.json} below a module that belongs to the module.
 *
 * <p>The files read are the ones a commit would carry, as the other repository checks read them: build output
 * that git ignores, such as a framework's {@code .next/package.json} or a bundler's {@code dist/cjs} stub, is
 * not a node project anybody wrote. Outside a working tree, or without git, a walk stands in that passes over
 * the usual output and installation directories instead. A directory a child module owns is left to that
 * module either way.
 */
@UtilityClass
public final class NodeManifests {

    /**
     * The file that describes an npm package.
     */
    public static final String MANIFEST = "package.json";

    /**
     * The directory npm packages are installed in.
     */
    public static final String MODULES = "node_modules";

    private static final Set<String> PRUNED = Set.of("node_modules", "target", ".git", "dist", ".next", "build");

    /**
     * Lists the manifests of one module.
     *
     * @param module  the module directory, absolute and normalized
     * @param skipped the directories that belong to something else: child modules and the build directory
     * @return the manifests, sorted
     */
    public static List<Path> in(Path module, Collection<Path> skipped) {
        return manifests(files(module, skipped));
    }

    /**
     * Picks the manifests out of a module's files.
     *
     * @param files the module's files, as {@link #files} lists them
     * @return the manifests among them, in the same order
     */
    public static List<Path> manifests(Collection<Path> files) {
        return files.stream().filter(file -> MANIFEST.equals(String.valueOf(file.getFileName()))).toList();
    }

    /**
     * Lists every file of one module that a commit would carry, read the way {@link #in} reads manifests.
     *
     * @param module  the module directory, absolute and normalized
     * @param skipped the directories that belong to something else: child modules and the build directory
     * @return the files, sorted
     */
    public static List<Path> files(Path module, Collection<Path> skipped) {
        return Repository.committableFiles(module).orElseGet(() -> walked(module)).stream()
            .map(Path::normalize)
            .filter(file -> skipped.stream().noneMatch(file::startsWith))
            .sorted()
            .toList();
    }

    private static List<Path> walked(Path module) {
        ManifestWalk walk = new ManifestWalk(module);
        try {
            Files.walkFileTree(module, walk);
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not walk " + module + " for its files", exception);
        }
        return walk.files();
    }

    /**
     * Collects every file below a module, without entering output or installation directories.
     */
    private static final class ManifestWalk implements FileVisitor<Path> {

        private final Path module;
        private final List<Path> files;

        ManifestWalk(Path module) {
            this.module = module;
            this.files = new ArrayList<>();
        }

        List<Path> files() {
            return List.copyOf(this.files);
        }

        @Override
        public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes) {
            boolean pruned = !directory.equals(this.module) && PRUNED.contains(String.valueOf(directory.getFileName()));
            return pruned ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
        }

        @Override
        public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
            if (attributes.isRegularFile()) {
                this.files.add(file);
            }
            return FileVisitResult.CONTINUE;
        }

        @Override
        public FileVisitResult visitFileFailed(Path file, IOException exception) throws IOException {
            throw exception;
        }

        @Override
        public FileVisitResult postVisitDirectory(Path directory, @Nullable IOException exception) throws IOException {
            Optional<IOException> failure = Optional.ofNullable(exception);
            if (failure.isPresent()) {
                throw failure.get();
            }
            return FileVisitResult.CONTINUE;
        }
    }
}
