package eu.ciechanowiec.airness.maven.repository;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * The roles are matched as Ant patterns against the path from the working tree root.
 */
class FileRolesTest {

    private static final String PICTURE = "docs/photo.jpg";

    @Test
    void matchesAPatternAtTheRootAndAtAnyDepth() {
        FileRoles roles = FileRoles.indented();
        assertAll(
            () -> assertTrue(roles.exempts("table.tsv")),
            () -> assertTrue(roles.exempts("data/nested/table.tsv")),
            () -> assertTrue(roles.exempts("target/notes.txt")),
            () -> assertTrue(roles.exempts("module/target/classes/notes.txt")),
            () -> assertTrue(roles.exempts(".idea/workspace.xml")),
            () -> assertFalse(roles.exempts("module/.idea/workspace.xml")),
            () -> assertFalse(roles.exempts("targets/notes.txt")),
            () -> assertFalse(roles.exempts("table.tsv.md"))
        );
    }

    @Test
    void lintsAroundTheNonSourceFilesTheLintersName() {
        assertAll(
            () -> assertTrue(FileRoles.linted().exempts(PICTURE), "the linters' list names a JPEG picture"),
            () -> assertFalse(FileRoles.indented().exempts(PICTURE), "the indentation check reads only decoded text"),
            () -> assertTrue(FileRoles.linted().exempts("table.tsv"), "and the roles stated here hold for both")
        );
    }

    @Test
    void namesEveryRoleItExempts() {
        assertTrue(
            FileRoles.linted().patterns().containsAll(FileRoles.indented().patterns()),
            "a clean verdict is logged with every pattern that narrowed it"
        );
    }
}
