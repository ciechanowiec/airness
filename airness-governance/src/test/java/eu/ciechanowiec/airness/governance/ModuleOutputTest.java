package eu.ciechanowiec.airness.governance;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The files of a module's sources or output are listed by their suffix, in order, and none for an absent directory.
 */
class ModuleOutputTest {

    @TempDir
    private Path directory;

    @Test
    @SneakyThrows
    void listsTheFilesWithTheSuffixInOrder() {
        Path classes = Files.createDirectories(this.directory.resolve("classes/example"));
        Files.writeString(classes.resolve("Zeta.class"), "");
        Files.writeString(classes.resolve("Alpha.class"), "");
        Files.writeString(classes.resolve("notes.txt"), "");

        assertEquals(
            List.of(classes.resolve("Alpha.class"), classes.resolve("Zeta.class")),
            ModuleOutput.files(this.directory.resolve("classes"), ModuleOutput.CLASS_SUFFIX)
        );
        assertEquals(3, ModuleOutput.files(this.directory.resolve("classes"), "").size(), "an empty suffix lists all");
    }

    @Test
    void listsNothingForADirectoryThatIsAbsent() {
        assertEquals(List.of(), ModuleOutput.files(this.directory.resolve("absent"), ModuleOutput.CLASS_SUFFIX));
    }
}
