package eu.ciechanowiec.airness.governance.markdown;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.Repository;
import eu.ciechanowiec.airness.governance.asset.EntryFileRules;
import eu.ciechanowiec.airness.governance.node.PackageManifest;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Every repository file and npm script an {@code AGENTS.md} names still exists.
 *
 * <p>Every {@code AGENTS.md} in the committable tree is read, at the root and in each directory that
 * carries one, because an agent reads the nearest. A path is tried beside the document first and then at
 * the repository root: a nested document names files of its own directory, and also files the root holds.
 * What the union still catches is the one thing this is for, a name that resolves nowhere. A path resolves to a
 * committable file or a directory holding one, named in the case git records, as a Markdown link does: a file
 * git ignores, such as a local settings file, and a name in another case exist on the author's disk alone and
 * resolve nowhere in a fresh clone.
 *
 * <p>The npm scripts and dependencies are the node layer's input, read from the {@code package.json} beside
 * the document and at the root. A token that starts with a declared dependency is a module specifier, such as
 * {@code @airness/node/tsconfig.json}, rather than a repository path. So is a path into the installed copy of a
 * declared dependency, such as the {@code node_modules/next/dist/server/lib/generate-agent-files.js} that the
 * block {@code next dev} writes into an {@code AGENTS.md} names: the lockfile decides that copy, so a fresh clone
 * holds it once installed, and the file must exist in the copy installed beside the document or at the root. A
 * script name must be declared by one of those two manifests, and where neither exists no script is judged, since
 * no npm script could be meant.
 */
public final class InstructionReferenceCheck {

    private static final String STALE
        = "Agent instruction files that name a file which does not exist (fix or remove each reference)";
    private static final String UNDECLARED = "Agent instruction files that name an npm script no package.json "
        + "beside them or at the root declares (fix or remove each reference)";
    /*
     * The node gate ids a script family also matches. Documenting a gate is not naming a script.
     */
    private static final Set<String> GATES = Set.of("knip");

    private final Path root;
    private final List<Path> documents;
    private final Set<String> committable;
    private final Function<Path, Optional<PackageManifest>> manifests;

    /**
     * Names the working tree whose instruction files are read, and how a directory's {@code package.json} is
     * read.
     *
     * @param root      the working tree root
     * @param manifests the manifest in a directory, or empty where it has none
     */
    public InstructionReferenceCheck(Path root, Function<Path, Optional<PackageManifest>> manifests) {
        this.root = root;
        this.manifests = manifests;
        List<Path> files = Repository.trackedFiles(root);
        this.documents = files.stream()
            .filter(file -> EntryFileRules.INSTRUCTIONS.equals(String.valueOf(file.getFileName())))
            .sorted()
            .toList();
        this.committable = files.stream().map(file -> slashed(root.relativize(file)))
            .flatMap(file -> Stream.concat(Stream.of(file), MarkdownLinks.ancestors(file)))
            .collect(Collectors.toUnmodifiableSet());
    }

    /**
     * How many instruction files the check reads.
     *
     * @return the document count
     */
    public int scanned() {
        return this.documents.size();
    }

    /**
     * The references that resolve to nothing.
     *
     * @return one verdict for files and one for npm scripts
     */
    public List<Findings> findings() {
        return List.of(
            new Findings(STALE, this.documents.stream().flatMap(this::stale).toList()),
            new Findings(UNDECLARED, this.documents.stream().flatMap(this::undeclared).toList())
        );
    }

    private Stream<String> stale(Path document) {
        Path directory = this.directory(document);
        Set<String> packages = this.near(document).stream()
            .flatMap(manifest -> manifest.dependencies().stream())
            .collect(Collectors.toSet());
        return InstructionReferences.paths(Repository.readText(document).orElse("")).stream()
            .filter(path -> !packages.contains(InstructionReferences.specifierPackage(path)))
            .filter(
                path -> InstructionReferences.installedSpecifier(path)
                    .filter(specifier -> packages.contains(InstructionReferences.specifierPackage(specifier)))
                    .map(specifier -> this.absentFromInstall(directory, specifier))
                    .orElseGet(() -> this.missing(directory, path) && this.missing(this.root, path))
            )
            .map(path -> this.root.relativize(document) + ": " + path);
    }

    // Whether the installed copy of a declared dependency lacks the file a node_modules path names. The lockfile
    // rather than the commit decides that copy, so a fresh clone holds it once the harness has installed the
    // project, and the file is judged against the copy beside the document or at the root: a file the installed
    // release no longer ships is missing. Where neither holds the package, as before any install, nothing is known
    // and nothing is reported. The specifier is normalized, so it cannot climb out of the package it names.
    private boolean absentFromInstall(Path directory, String specifier) {
        String name = InstructionReferences.specifierPackage(specifier);
        List<Path> modules = Stream.of(directory, this.root)
            .distinct()
            .map(base -> base.resolve(InstructionReferences.MODULES))
            .filter(installs -> Files.isDirectory(installs.resolve(name)))
            .toList();
        return !modules.isEmpty()
            && modules.stream().noneMatch(installs -> Files.isRegularFile(installs.resolve(specifier)));
    }

    // Whether a fresh clone lacks the file. It holds a file committed or committable, named in the case git
    // records, as MarkdownLinks reads a link. A file on disk that git ignores, or one named in another case, is
    // missing from that clone, as is any path outside the repository.
    private boolean missing(Path base, String path) {
        Path resolved = base.resolve(path).normalize();
        boolean inside = resolved.startsWith(this.root);
        return !inside || !this.committable.contains(slashed(this.root.relativize(resolved)));
    }

    private static String slashed(Path relative) {
        return relative.toString().replace(File.separatorChar, '/');
    }

    private Stream<String> undeclared(Path document) {
        List<PackageManifest> near = this.near(document);
        Set<String> scripts = near.stream().flatMap(manifest -> manifest.scripts().stream()).collect(
            Collectors.toSet()
        );
        return near.isEmpty() ? Stream.empty() : InstructionReferences.scripts(Repository.readText(document).orElse(""))
            .stream()
            .filter(script -> !scripts.contains(script) && !GATES.contains(script))
            .map(script -> this.root.relativize(document) + ": " + script);
    }

    private List<PackageManifest> near(Path document) {
        return Stream.of(this.directory(document), this.root)
            .distinct()
            .map(this.manifests)
            .flatMap(Optional::stream)
            .toList();
    }

    private Path directory(Path document) {
        return Optional.ofNullable(document.getParent()).orElse(this.root);
    }
}
