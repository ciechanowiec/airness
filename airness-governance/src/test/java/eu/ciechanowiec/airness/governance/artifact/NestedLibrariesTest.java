package eu.ciechanowiec.airness.governance.artifact;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.ArchiveFixture;
import eu.ciechanowiec.airness.governance.Findings;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * An executable archive nests its compile and runtime dependencies and the Spring Boot plugin's tools, and nothing the
 * module needs only to compile.
 */
class NestedLibrariesTest {

    private static final String LIBRARY = "BOOT-INF/lib/library-1.0.0.jar";
    private static final String COMPILER = "BOOT-INF/lib/compiler-only-2.0.0.jar";
    private static final String TOOLS = "BOOT-INF/lib/spring-boot-jarmode-tools-4.2.1.jar";

    @TempDir
    private Path directory;

    @Test
    void refusesALibraryTheModuleDoesNotRunWith() {
        Path library = this.library();
        List<Findings> findings = new NestedLibraries(
            this.nesting(Map.of(LIBRARY, bytes(library), COMPILER, text("compiler"), TOOLS, text("tools"))),
            List.of(library), List.of()
        ).findings();
        assertAll(
            () -> assertEquals(List.of(COMPILER), findings.getFirst().offences()),
            () -> assertTrue(findings.getFirst().headline().contains("<optional>true</optional>")),
            () -> assertTrue(findings.getLast().clean())
        );
    }

    @Test
    void refusesALibraryUnderTheNameOfADependencyWithOtherBytes() {
        assertEquals(
            List.of(LIBRARY),
            new NestedLibraries(this.nesting(Map.of(LIBRARY, text("changed"))), List.of(this.library()), List.of())
                .findings().getFirst().offences()
        );
    }

    @Test
    void refusesALibraryTheSbomSaysIsLeftOut() {
        Path library = this.library();
        assertEquals(
            List.of(LIBRARY),
            new NestedLibraries(
                this.nesting(Map.of(LIBRARY, bytes(library))), List.of(library), List.of("library-1.0.0.jar")
            ).findings().getLast().offences()
        );
    }

    @Test
    void leavesAnArchiveThatNestsNothingAlone() {
        Path plain = new ArchiveFixture(this.directory).jar(Map.of("lib/other.jar", "x", "com/example/A.class", "a"));
        assertTrue(
            new NestedLibraries(plain, List.of(), List.of("other.jar")).findings().stream().allMatch(Findings::clean)
        );
    }

    private Path library() {
        return new ArchiveFixture(this.directory).jar(Map.of("org/library/Library.class", "library"));
    }

    @SneakyThrows
    private Path nesting(Map<String, byte[]> entries) {
        Path jar = this.directory.resolve("application.jar");
        try (JarOutputStream output = new JarOutputStream(Files.newOutputStream(jar))) {
            output.putNextEntry(new JarEntry("BOOT-INF/lib/"));
            entries.forEach((name, content) -> write(output, name, content));
        }
        return jar;
    }

    @SneakyThrows
    private static void write(JarOutputStream output, String name, byte[] content) {
        output.putNextEntry(new JarEntry(name));
        output.write(content);
    }

    @SneakyThrows
    private static byte[] bytes(Path file) {
        return Files.readAllBytes(file);
    }

    private static byte[] text(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
