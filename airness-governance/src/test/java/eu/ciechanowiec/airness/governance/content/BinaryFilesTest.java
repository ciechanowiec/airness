package eu.ciechanowiec.airness.governance.content;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.SelfModules;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;

/**
 * The file roles the encoding check passes over as binary are the ones the editorconfig check excludes as binary,
 * so a file one check leaves alone the other does too.
 */
class BinaryFilesTest {

    private static final Pattern EXCLUDED_SUFFIX = Pattern.compile("\"\\*\\*/\\*\\.([a-z0-9]+)\"");
    private static final String ROLES
        = "airness-maven-plugin/src/main/java/eu/ciechanowiec/airness/maven/repository/FileRoles.java";
    // Excluded from the editorconfig check for its tabs, which are its format, and read as text everywhere else.
    private static final Set<String> TEXT = Set.of("tsv");

    @Test
    @SneakyThrows
    void passesOverEveryBinaryFormatTheEditorconfigCheckExempts() {
        String roles = Files.readString(SelfModules.repository().resolve(ROLES));
        Set<String> excluded = EXCLUDED_SUFFIX.matcher(roles).results().map(match -> match.group(1))
            .filter(suffix -> !TEXT.contains(suffix)).collect(Collectors.toCollection(TreeSet::new));
        Set<String> missing = new TreeSet<>(excluded);
        missing.removeAll(BinaryFiles.SUFFIXES);
        assertEquals(Set.of(), missing, "a suffix the editorconfig check excludes as binary");
        assertTrue(excluded.contains("png"), "the roles were read");
    }

    @Test
    void readsTheSuffixInAnyCaseAndTheContentWhereTheSuffixSaysNothing() {
        assertTrue(BinaryFiles.binary(Path.of("a/Photo.JPG"), new byte[] {'a'}), "a suffix in capitals");
        assertFalse(BinaryFiles.binary(Path.of("a/notes.txt"), new byte[] {'a'}), "text without a NUL byte");
        assertFalse(BinaryFiles.binary(Path.of("a/Makefile"), new byte[] {'a'}), "a name without a suffix");
    }
}
