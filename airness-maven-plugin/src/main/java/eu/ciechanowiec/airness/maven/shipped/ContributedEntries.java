package eu.ciechanowiec.airness.maven.shipped;

import java.io.InputStream;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import lombok.SneakyThrows;

/**
 * The entries a dependency archive contributes to a module's finished archive.
 *
 * <p>An entry of a dependency archive counts when the finished archive holds an entry of the same name, as a shade
 * copies one, or when the finished archive nests the whole dependency archive under its file name, as a JAR under
 * {@code BOOT-INF/lib/} or {@code lib/} is. An entry a packaging filter leaves out of the finished archive is not
 * contributed, so whatever reads it reads only what the product ships.
 */
public final class ContributedEntries {

    private static final Set<String> ARCHIVES = Set.of(".jar", ".war");

    private final Set<String> shipped;
    private final Set<String> nested;

    /**
     * Holds the entry names of a finished archive.
     *
     * @param shipped the names of the files the finished archive holds
     */
    ContributedEntries(Set<String> shipped) {
        this.shipped = Set.copyOf(shipped);
        this.nested = shipped.stream().map(name -> name.substring(name.lastIndexOf('/') + 1))
            .collect(Collectors.toUnmodifiableSet());
    }

    /**
     * Reads the entry names of a finished archive.
     *
     * @param finished the finished archive
     * @return what each dependency archive contributes to it
     */
    @SneakyThrows
    static ContributedEntries of(Path finished) {
        ReportNotices.readable(finished);
        try (ZipFile zip = new ZipFile(finished.toFile())) {
            return new ContributedEntries(
                zip.stream().filter(entry -> !entry.isDirectory()).map(ZipEntry::getName)
                    .collect(Collectors.toUnmodifiableSet())
            );
        }
    }

    /**
     * Reads what one dependency archive contributes.
     *
     * @param <T>     what the reader finds
     * @param archive the dependency archive
     * @param reader  what is read from the open archive
     * @return what the reader found, or nothing for a dependency that is not a JAR or a web archive
     */
    @SneakyThrows
    <T> List<T> read(Path archive, Function<Contribution, List<T>> reader) {
        if (ARCHIVES.stream().noneMatch(String.valueOf(archive)::endsWith)) {
            return List.of();
        }
        ReportNotices.readable(archive);
        boolean whole = this.nested.contains(String.valueOf(archive.getFileName()));
        try (ZipFile zip = new ZipFile(archive.toFile())) {
            List<String> files = zip.stream().filter(entry -> !entry.isDirectory()).map(ZipEntry::getName).toList();
            return reader.apply(new Contribution(zip, files, whole, this.shipped));
        }
    }

    /**
     * One open dependency archive and the part of it the finished archive ships.
     */
    public static final class Contribution {

        private final ZipFile zip;
        private final List<String> files;
        private final boolean whole;
        private final Set<String> shipped;

        private Contribution(ZipFile zip, List<String> files, boolean whole, Set<String> shipped) {
            this.zip = zip;
            this.files = List.copyOf(files);
            this.whole = whole;
            this.shipped = shipped;
        }

        /**
         * The names of every file the dependency archive holds, contributed or not.
         *
         * @return the entry names
         */
        List<String> files() {
            return this.files;
        }

        /**
         * The files of the dependency archive that the finished archive ships.
         *
         * @return the contributed entries
         */
        Stream<ZipEntry> contributed() {
            return this.files.stream().filter(this::contributes)
                .flatMap(name -> Optional.ofNullable(this.zip.getEntry(name)).stream());
        }

        /**
         * Whether the finished archive ships a file of the dependency archive.
         *
         * @param name the entry name in the dependency archive
         * @return whether the finished archive holds that entry or nests the whole dependency archive
         */
        boolean contributes(String name) {
            return this.whole || this.shipped.contains(name);
        }

        /**
         * Reads the start of a Ruby gem specification.
         *
         * @param entry the specification
         * @param limit the most bytes read
         * @return the text, empty when it is not UTF-8 text
         */
        Optional<String> specification(ZipEntry entry, int limit) {
            return ReportNotices.specification(this.zip, entry, limit);
        }

        /**
         * Reads a legal file of the dependency archive whole, as the notices read one.
         *
         * @param name the legal file's entry name
         * @return its text, empty when it is not UTF-8 text
         */
        Optional<String> legal(String name) {
            return ReportNotices.text(Path.of(this.zip.getName()), this.zip, this.entry(name));
        }

        /**
         * Reads the legal files of an archive the dependency archive nests, as the notices read one.
         *
         * @param name the nested archive's entry name
         * @return the text of each legal file, by its name in the nested archive
         */
        Map<String, String> nestedLegal(String name) {
            return ReportNotices.nested(this.open(name), Path.of(this.zip.getName(), name));
        }

        /**
         * Opens an entry of the dependency archive by its name.
         *
         * @param name the entry name
         * @return its bytes, to be closed by the caller
         */
        @SneakyThrows
        InputStream open(String name) {
            return this.zip.getInputStream(this.entry(name));
        }

        private ZipEntry entry(String name) {
            String archive = this.zip.getName();
            return Objects.requireNonNull(this.zip.getEntry(name), () -> "No entry " + name + " in " + archive);
        }
    }
}
