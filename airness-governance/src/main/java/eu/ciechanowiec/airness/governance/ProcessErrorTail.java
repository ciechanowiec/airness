package eu.ciechanowiec.airness.governance;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Keeps the end of a program's standard error, so that a failure the program explains can be reported with its
 * explanation.
 *
 * <p>A program that fails says why on its standard error, and an exit code alone leaves the harness to guess,
 * as telling a user to run {@code git init} for a repository git refused to read because of its owner. The
 * output goes to a temporary file rather than a pipe, so a program that writes much of it can never block on a
 * pipe nobody reads, and only its last two kibibytes are read back.
 */
public final class ProcessErrorTail implements AutoCloseable {

    private static final int LIMIT = 2048;
    private static final String CUT = "...";

    private final Path file;

    private ProcessErrorTail(Path file) {
        this.file = file;
    }

    /**
     * Sends the standard error of the program {@code builder} starts to a new temporary file.
     *
     * @param builder the builder of the program, whose error output this redirects
     * @return the record of the program's error output, which the caller closes once the program has ended
     * @throws UncheckedIOException when the temporary file cannot be created
     */
    public static ProcessErrorTail of(ProcessBuilder builder) {
        try {
            Path file = Files.createTempFile("airness-error-", ".log");
            builder.redirectError(file.toFile());
            return new ProcessErrorTail(file);
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not create a file for a program's error output", exception);
        }
    }

    /**
     * The end of what the program wrote to its standard error, with surrounding whitespace removed. A byte
     * sequence that is not UTF-8 is replaced rather than refused, since the text only explains a failure.
     *
     * @return the last two kibibytes of the error output as text, led by {@code ...} when earlier output
     *         was cut, or an empty string when the program wrote none
     * @throws UncheckedIOException when the file cannot be read
     */
    public String text() {
        try (InputStream stream = Files.newInputStream(this.file)) {
            long start = Math.max(0, Files.size(this.file) - LIMIT);
            stream.skipNBytes(start);
            String text = new String(stream.readAllBytes(), StandardCharsets.UTF_8).strip();
            return start > 0 ? CUT + text : text;
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not read a program's error output from " + this.file, exception);
        }
    }

    /**
     * Deletes the temporary file.
     *
     * @throws UncheckedIOException when the file cannot be deleted
     */
    @Override
    public void close() {
        try {
            Files.deleteIfExists(this.file);
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not delete " + this.file, exception);
        }
    }
}
