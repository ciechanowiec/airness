package eu.ciechanowiec.airness.maven.shipped;

import eu.ciechanowiec.airness.governance.artifact.ForeignFiles;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;

/**
 * Bounded textual license entries read inside an archive without extracting paths.
 */
@UtilityClass
final class ReportNotices {

    private static final List<String> ARCHIVES = List.of(".jar", ".war");
    private static final int MAX_BYTES = 4_194_304;
    // A legal file may be named after its component, as FastDoubleParser-ThirdParty-LICENSE is.
    private static final Pattern NAME = Pattern.compile(
        "(?i)(?:.*/)?(?:[a-z0-9._]{1,40}-){0,3}(?:licen[cs]e|copying|notice)(?:-[a-z0-9]{1,20}){0,3}"
            + "(?:\\.(?:txt|md|markdown|rst|mit|bsd|apache))?"
    );
    // Source code and templates, such as a library's licenses.rb or a generator's LICENSE.txt.tt, are not legal texts.
    private static final Pattern CODE = Pattern.compile(
        "(?i).*\\.(?:rb|tt|erb|java|kt|groovy|scala|js|mjs|cjs|ts|py|class)"
    );
    private static final Pattern PRIVATE = Pattern.compile(
        "(?i).*?(?:key|secret|token|private|password|credential|cert).*?"
    );

    @SneakyThrows
    static Map<String, String> read(Path archive) {
        readable(archive);
        String filename = archive.toString();
        if (ARCHIVES.stream().noneMatch(filename::endsWith)) {
            return Map.of();
        }
        try (ZipFile zip = new ZipFile(archive.toFile())) {
            return zip.stream().filter(ReportNotices::notice)
                .flatMap(entry -> text(archive, zip, entry).stream().map(value -> Map.entry(entry.getName(), value)))
                .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue));
        }
    }

    /*
     * A legal file is read wherever the archive keeps it, under the names a license file is usually given and under
     * every name the repackaging filter leaves out, so that no text the filter drops is missing from the notices.
     */
    private static boolean notice(ZipEntry entry) {
        return !entry.isDirectory() && notice(entry.getName());
    }

    /**
     * Whether an archive entry, not a directory, is a legal file the notices read.
     *
     * @param name the entry name
     * @return whether the notices carry the entry's text
     */
    static boolean notice(String name) {
        String file = name.substring(name.lastIndexOf('/') + 1);
        boolean named = NAME.matcher(name).matches() || ForeignFiles.legalName(file);
        return named && !CODE.matcher(file).matches() && safe(name);
    }

    /**
     * Refuses an archive that is not a regular file of its own, such as a link pointing elsewhere.
     *
     * @param archive the dependency archive
     * @throws IllegalStateException when the archive is missing or a symbolic link
     */
    static void readable(Path archive) {
        if (!Files.isRegularFile(archive) || Files.isSymbolicLink(archive)) {
            throw new IllegalStateException("Unreadable dependency archive: " + archive);
        }
    }

    /**
     * Whether an entry name stays inside the archive and its file name names no private material. Only the file name
     * is judged, because a package such as com.twelvemonkeys holds the word key without holding a key.
     *
     * @param name the entry name
     * @return whether the entry may be read
     */
    static boolean safe(String name) {
        String file = name.substring(name.lastIndexOf('/') + 1);
        return !PRIVATE.matcher(file).matches() && !name.contains("..") && !name.startsWith("/");
    }

    /**
     * Reads a legal file of an archive whole. A legal text too large to read is not skipped, because the repackaging
     * filter drops it from the product and the notices would then carry it nowhere.
     *
     * @param archive the archive, which a refusal names
     * @param zip     the open archive
     * @param entry   the legal file
     * @return the text, empty when it is not UTF-8 text
     * @throws IllegalStateException when the file is larger than the notices read
     */
    @SneakyThrows
    static Optional<String> text(Path archive, ZipFile zip, ZipEntry entry) {
        if (entry.getSize() > MAX_BYTES) {
            throw oversized(archive, entry);
        }
        try (InputStream input = zip.getInputStream(entry)) {
            return bounded(input, archive, entry);
        }
    }

    /**
     * Reads the legal files of an archive nested in another one, each as {@link #text(Path, ZipFile, ZipEntry)} reads
     * one.
     *
     * @param nested  the nested archive's bytes, which are closed
     * @param archive where the nested archive is kept, which a refusal names
     * @return the text of each legal file, by its name in the nested archive
     */
    @SneakyThrows
    static Map<String, String> nested(InputStream nested, Path archive) {
        Map<String, String> texts = new TreeMap<>();
        try (ZipInputStream zip = new ZipInputStream(nested)) {
            for (Optional<ZipEntry> entry = next(zip); entry.isPresent(); entry = next(zip)) {
                ZipEntry legal = entry.get();
                if (notice(legal)) {
                    bounded(zip, archive, legal).ifPresent(text -> texts.put(legal.getName(), text));
                }
            }
        }
        return Map.copyOf(texts);
    }

    @SneakyThrows
    private static Optional<ZipEntry> next(ZipInputStream zip) {
        return Optional.ofNullable(zip.getNextEntry());
    }

    @SneakyThrows
    private static Optional<String> bounded(InputStream input, Path archive, ZipEntry entry) {
        byte[] bytes = input.readNBytes(MAX_BYTES + 1);
        if (bytes.length > MAX_BYTES) {
            throw oversized(archive, entry);
        }
        return decoded(bytes);
    }

    private static IllegalStateException oversized(Path archive, ZipEntry entry) {
        return new IllegalStateException(
            "The legal file " + entry.getName() + " in " + archive + " exceeds the " + MAX_BYTES
                + " bytes the notices read, so its text would be lost"
        );
    }

    /**
     * Reads the start of a textual entry: at most a bounded number of bytes, cut at the last whole line when the
     * entry is longer.
     *
     * @param zip   the open archive
     * @param entry the entry
     * @param limit the most bytes read
     * @return the text, empty when it is not UTF-8 text
     */
    static Optional<String> head(ZipFile zip, ZipEntry entry, int limit) {
        return decoded(start(zip, entry, limit));
    }

    /**
     * Reads the start of a Ruby gem specification as {@link #head(ZipFile, ZipEntry, int)} reads a text. The stub
     * comment RubyGems writes at its top separates the require paths with a NUL character, which is read as a space
     * rather than taken for binary content.
     *
     * @param zip   the open archive
     * @param entry the specification
     * @param limit the most bytes read
     * @return the text, empty when it is not UTF-8 text
     */
    static Optional<String> specification(ZipFile zip, ZipEntry entry, int limit) {
        return utf8(start(zip, entry, limit)).map(text -> text.replace('\0', ' '));
    }

    @SneakyThrows
    private static byte[] start(ZipFile zip, ZipEntry entry, int limit) {
        try (InputStream input = zip.getInputStream(entry)) {
            byte[] bytes = input.readNBytes(limit + 1);
            if (bytes.length <= limit) {
                return bytes;
            }
            int end = limit;
            while (end > 0 && bytes[end - 1] != '\n') {
                end--;
            }
            return Arrays.copyOf(bytes, end);
        }
    }

    private static Optional<String> decoded(byte[] bytes) {
        return utf8(bytes).filter(text -> text.indexOf('\0') < 0);
    }

    private static Optional<String> utf8(byte[] bytes) {
        try {
            return Optional.of(StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString());
        } catch (CharacterCodingException _) {
            return Optional.empty();
        }
    }
}
