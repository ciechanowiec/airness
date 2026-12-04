package eu.ciechanowiec.airness.governance.content;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.Repository;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CoderResult;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;
import java.util.OptionalInt;
import java.util.stream.Stream;

/**
 * Every text file the repository carries is UTF-8, the encoding its {@code .editorconfig} declares.
 *
 * <p>The checks that read text skip a file they cannot decode, as they skip a binary one, so a properties file saved
 * as ISO-8859-1 dropped out of the translation comparison and a Markdown file holding one Windows-1252 byte passed
 * every Markdown rule unread. The editorconfig linter cannot tell either, because it replaces a malformed byte rather
 * than refusing it. This check reads every committable file whose role is not binary and names each one that is not
 * UTF-8, with the offset of its first byte that is not.
 */
public final class EncodingCheck {

    private static final String UNDECODABLE = "Text files that are not UTF-8, which every check that reads text "
        + "passes over unread (save each as UTF-8, the encoding .editorconfig declares)";
    private static final int BUFFER = 8192;

    private final Path root;
    private final List<Path> files;

    /**
     * Names the working tree whose files are read.
     *
     * @param root the working tree root
     */
    public EncodingCheck(Path root) {
        this.root = root;
        this.files = Repository.trackedFiles(root).stream()
            .filter(file -> Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS))
            .toList();
    }

    /**
     * How many files the check reads.
     *
     * @return the file count
     */
    public int scanned() {
        return this.files.size();
    }

    /**
     * The text files that are not UTF-8, each with the offset of its first byte that is not.
     *
     * @return one verdict
     */
    public List<Findings> findings() {
        List<String> undecodable = this.files.stream().flatMap(this::undecodable).toList();
        return List.of(new Findings(UNDECODABLE, undecodable));
    }

    private Stream<String> undecodable(Path file) {
        byte[] bytes = read(file);
        if (BinaryFiles.binary(file, bytes)) {
            return Stream.empty();
        }
        return malformedAt(bytes).stream()
            .mapToObj(offset -> this.root.relativize(file) + ": not UTF-8 at byte " + offset);
    }

    /**
     * Where the first byte sequence that is not UTF-8 starts, a sequence cut off at the end of the file included.
     *
     * @param bytes the content
     * @return the offset, or nothing when the content is UTF-8
     */
    static OptionalInt malformedAt(byte[] bytes) {
        CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT);
        ByteBuffer input = ByteBuffer.wrap(bytes);
        CharBuffer output = CharBuffer.allocate(BUFFER);
        CoderResult result = decoder.decode(input, output, true);
        while (result.isOverflow()) {
            output.clear();
            result = decoder.decode(input, output, true);
        }
        return result.isError() ? OptionalInt.of(input.position()) : OptionalInt.empty();
    }

    private static byte[] read(Path file) {
        try {
            return Files.readAllBytes(file);
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not read " + file, exception);
        }
    }
}
