package eu.ciechanowiec.airness.governance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;

class ProcessErrorTailTest {

    @Test
    @SneakyThrows
    void keepsWhatAProgramWroteToItsErrorOutput() {
        ProcessBuilder builder = new ProcessBuilder("sh", "-c", "printf 'refused\\n' >&2; exit 3");
        try (ProcessErrorTail error = ProcessErrorTail.of(builder)) {
            assertEquals(3, builder.start().waitFor());
            assertEquals("refused", error.text());
        }
    }

    @Test
    @SneakyThrows
    void keepsOnlyTheEndOfALongErrorOutput() {
        ProcessBuilder builder = new ProcessBuilder(
            "sh", "-c", "head -c 5000 /dev/zero | tr '\\0' a >&2; printf b >&2"
        );
        try (ProcessErrorTail error = ProcessErrorTail.of(builder)) {
            builder.start().waitFor();
            String text = error.text();
            assertTrue(text.startsWith("...a"), "a cut output says so");
            assertTrue(text.endsWith("ab"), "the end of the output is the part kept");
            assertEquals(2048 + "...".length(), text.length(), "two kibibytes are kept");
        }
    }

    @Test
    void deletesItsFileWhenClosed() {
        ProcessBuilder builder = new ProcessBuilder("sh", "-c", "true");
        ProcessErrorTail error = ProcessErrorTail.of(builder);
        Path file = builder.redirectError().file().toPath();
        try (error) {
            run(builder);
            assertEquals("", error.text(), "a program that wrote nothing leaves no text");
        }
        assertFalse(Files.exists(file), "no temporary file is left behind");
    }

    @Test
    @SneakyThrows
    void failsLoudlyWhenItsFileCannotBeReadOrDeleted() {
        ProcessBuilder builder = new ProcessBuilder("sh", "-c", "true");
        ProcessErrorTail error = ProcessErrorTail.of(builder);
        Path file = builder.redirectError().file().toPath();
        try (error) {
            Files.delete(file);
            Files.writeString(Files.createDirectories(file).resolve("kept"), "kept\n");
            assertThrows(UncheckedIOException.class, error::text, "a directory in place of the file is no output");
            assertThrows(UncheckedIOException.class, error::close, "a directory that holds a file stays");
            Files.delete(file.resolve("kept"));
        }
        assertFalse(Files.exists(file));
    }

    @Test
    void namesEveryKeptLineInTheOrderWritten() {
        ProcessBuilder builder = new ProcessBuilder(List.of("sh", "-c", "printf 'one\\ntwo\\n' >&2"));
        try (ProcessErrorTail error = ProcessErrorTail.of(builder)) {
            run(builder);
            assertEquals(List.of("one", "two"), error.text().lines().toList());
        }
    }

    @SneakyThrows
    private static void run(ProcessBuilder builder) {
        builder.start().waitFor();
    }
}
