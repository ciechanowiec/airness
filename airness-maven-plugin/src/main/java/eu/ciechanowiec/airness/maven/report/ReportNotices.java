package eu.ciechanowiec.airness.maven.report;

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
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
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

    /*
     * A legal text too large to read is not skipped, because the repackaging filter drops it from the product and
     * the notices would then carry it nowhere.
     */
    @SneakyThrows
    private static Optional<String> text(Path archive, ZipFile zip, ZipEntry entry) {
        if (entry.getSize() > MAX_BYTES) {
            throw oversized(archive, entry);
        }
        try (InputStream input = zip.getInputStream(entry)) {
            byte[] bytes = input.readNBytes(MAX_BYTES + 1);
            if (bytes.length > MAX_BYTES) {
                throw oversized(archive, entry);
            }
            return decoded(bytes);
        }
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
    @SneakyThrows
    static Optional<String> head(ZipFile zip, ZipEntry entry, int limit) {
        try (InputStream input = zip.getInputStream(entry)) {
            byte[] bytes = input.readNBytes(limit + 1);
            if (bytes.length <= limit) {
                return decoded(bytes);
            }
            int end = limit;
            while (end > 0 && bytes[end - 1] != '\n') {
                end--;
            }
            return decoded(Arrays.copyOf(bytes, end));
        }
    }

    private static Optional<String> decoded(byte[] bytes) {
        try {
            String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
            return text.indexOf('\0') >= 0 ? Optional.empty() : Optional.of(text);
        } catch (CharacterCodingException _) {
            return Optional.empty();
        }
    }
}
