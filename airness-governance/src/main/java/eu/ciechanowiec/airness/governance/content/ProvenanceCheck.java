package eu.ciechanowiec.airness.governance.content;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.Repository;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * Every committed binary of a kind that is usually someone else's work declares its license beside it.
 *
 * <p>The license check reads what a package manager resolves. A font, a WebAssembly module, a native library or a
 * model a project commits itself passes every gate without one. Such a file therefore carries a sidecar named after
 * it with {@code .license} appended, in the REUSE format: at least one {@code SPDX-FileCopyrightText:} line and one
 * {@code SPDX-License-Identifier:} line, whose license the allowlist admits or which is the project's own. The
 * declared files reach the product's notices like any other component.
 *
 * <p>Images, audio, video and documents are left alone, because they are overwhelmingly the project's own.
 *
 * <p>A file the build downloads, rather than a file the project commits, is someone else's work whatever its kind,
 * and it reaches the product all the same, so it declares its provenance too: the module whose build downloads it
 * commits the sidecar named after it under {@value #DOWNLOADS}, because the file itself lives only in the build
 * directory.
 */
public final class ProvenanceCheck {

    /**
     * The suffix of the file that declares another file's provenance.
     */
    public static final String SIDECAR = ".license";

    /**
     * The directory of a module that holds the declaration of each file the module's build downloads.
     */
    public static final String DOWNLOADS = "src/main/downloads";

    private static final Set<String> SUFFIXES = Set.of(
        "ttf", "otf", "woff", "woff2", "eot", "pfb", "wasm", "bcmap", "so", "dll", "dylib", "exe", "bin", "jar",
        "war", "ear", "class", "onnx", "safetensors", "gguf", "tflite", "pt"
    );
    private static final String COPYRIGHT = "SPDX-FileCopyrightText:";
    private static final String LICENSE = "SPDX-License-Identifier:";

    private final Path root;
    private final Predicate<String> admitted;
    private final List<Download> downloads;

    /**
     * Names the working tree and the licenses a declaration may name.
     *
     * @param root     the working tree root
     * @param admitted whether a declared license expression is admitted, by the allowlist or as the project's own
     */
    public ProvenanceCheck(Path root, Predicate<String> admitted) {
        this(root, admitted, List.of());
    }

    /**
     * Names the working tree, the licenses a declaration may name, and the files the builds of its modules download.
     *
     * @param root      the working tree root
     * @param admitted  whether a declared license expression is admitted, by the allowlist or as the project's own
     * @param downloads the files the builds download, each with where its declaration belongs
     */
    public ProvenanceCheck(Path root, Predicate<String> admitted, List<Download> downloads) {
        this.root = root;
        this.admitted = admitted;
        this.downloads = List.copyOf(downloads);
    }

    /**
     * The binaries that declare no provenance, or an incomplete or refused one.
     *
     * @return one verdict over the committed binaries and one over the downloaded files
     */
    public List<Findings> findings() {
        List<String> offences = binaries(this.root).flatMap(this::offence).toList();
        List<String> undeclared = this.downloads.stream().flatMap(this::undeclared).toList();
        return List.of(
            new Findings(
                "Committed third-party binaries without a provenance declaration (add a <file>" + SIDECAR
                    + " beside each with SPDX-FileCopyrightText: and SPDX-License-Identifier: lines)",
                offences
            ),
            new Findings(
                "Downloaded files without a provenance declaration (commit a <file>" + SIDECAR + " under " + DOWNLOADS
                    + " of the module that downloads it, with SPDX-FileCopyrightText: and SPDX-License-Identifier:"
                    + " lines)",
                undeclared
            )
        );
    }

    /**
     * The declarations of the binaries beneath one directory of the working tree.
     *
     * @param root  the working tree root
     * @param under the directory, such as a module's base directory
     * @return each declared binary, by its path relative to the working tree
     */
    public static List<Declaration> declared(Path root, Path under) {
        Path directory = under.toAbsolutePath().normalize();
        return binaries(root).filter(file -> file.toAbsolutePath().normalize().startsWith(directory))
            .flatMap(file -> declaration(file).stream().map(found -> found.relativeTo(root))).toList();
    }

    private Stream<String> undeclared(Download download) {
        return this.offence(download.file()).map(offence -> offence + " (downloaded from " + download.url() + ")");
    }

    private Stream<String> offence(Path file) {
        String name = String.valueOf(this.root.relativize(file));
        Optional<Declaration> declaration = declaration(file);
        if (declaration.isEmpty()) {
            return Stream.of(name + ": no " + name + SIDECAR + " with both lines");
        }
        String license = declaration.get().license();
        return this.admitted.test(license) ? Stream.empty()
            : Stream.of(name + ": " + license + " is neither admitted by the license allowlist nor the project's own");
    }

    private static Stream<Path> binaries(Path root) {
        return Repository.trackedFiles(root).stream()
            .filter(file -> Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS))
            .filter(ProvenanceCheck::thirdPartyKind);
    }

    private static boolean thirdPartyKind(Path file) {
        String name = String.valueOf(file.getFileName()).toLowerCase(Locale.ROOT);
        int dot = name.lastIndexOf('.');
        return dot >= 0 && SUFFIXES.contains(name.substring(dot + 1));
    }

    static Optional<Declaration> declaration(Path file) {
        return Optional.of(file.resolveSibling(file.getFileName() + SIDECAR))
            .filter(sidecar -> Files.isRegularFile(sidecar, LinkOption.NOFOLLOW_LINKS))
            .map(ProvenanceCheck::read)
            .flatMap(text -> declaration(file, text));
    }

    // A declaration is complete with a copyright line and exactly one license line.
    private static Optional<Declaration> declaration(Path file, String text) {
        List<String> licenses = values(text, LICENSE);
        boolean copyrighted = values(text, COPYRIGHT).stream().findAny().isPresent();
        boolean licensed = licenses.size() == 1;
        return Optional.of(text).filter(_ -> copyrighted && licensed)
            .map(declared -> new Declaration(file, licenses.getFirst(), declared));
    }

    private static List<String> values(String text, String tag) {
        return text.lines().map(String::strip).filter(line -> line.startsWith(tag))
            .map(line -> line.substring(tag.length()).strip()).filter(value -> !value.isEmpty()).toList();
    }

    private static String read(Path file) {
        try {
            return Files.readString(file);
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not read the provenance declaration " + file, exception);
        }
    }

    /**
     * One binary's declared provenance.
     *
     * @param file    the binary
     * @param license the declared license expression
     * @param text    the declaration as written
     */
    public record Declaration(Path file, String license, String text) {

        Declaration relativeTo(Path root) {
            return new Declaration(
                root.toAbsolutePath().normalize().relativize(
                    this.file.toAbsolutePath().normalize()
                ), this.license, this.text
            );
        }
    }
}
