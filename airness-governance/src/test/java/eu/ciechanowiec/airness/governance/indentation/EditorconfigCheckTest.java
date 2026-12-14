package eu.ciechanowiec.airness.governance.indentation;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.GitFixture;
import eu.ciechanowiec.airness.governance.Verdicts;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;

class EditorconfigCheckTest {

    private static final String EDITORCONFIG = ".editorconfig";

    private static final String EVERY_FILE = """
        root = true

        [*]
        end_of_line = lf
        insert_final_newline = true
        trim_trailing_whitespace = true
        indent_style = space
        indent_size = 4
        """;

    private static final String DEPARTURES = "depart from the .editorconfig";

    private static final String NOTES = "notes.txt";

    private static final String RECORDED = "feat(core): add the files the check reads";

    @Test
    void reportsAFileWithoutItsFinalNewlineByNameAndProperty() {
        Path root = fixture("editorconfig-final-newline").write(NOTES, "Notes").commit(RECORDED).root();
        List<String> offences = departures(check(root));
        assertEquals(1, offences.size(), offences::toString);
        assertTrue(offences.getFirst().startsWith("notes.txt@"), offences::toString);
        assertTrue(offences.getFirst().contains("insert_final_newline"), offences::toString);
    }

    @Test
    void reportsTrailingWhitespace() {
        Path root = fixture("editorconfig-trailing").write(NOTES, "Notes.   \n").commit(RECORDED).root();
        assertTrue(departures(check(root)).getFirst().contains("trim_trailing_whitespace"), "the line is named");
    }

    @Test
    void reportsALineEndingTheSectionDoesNotDeclare() {
        Path root = fixture("editorconfig-line-ending").write(NOTES, "Notes.\r\n").commit(RECORDED).root();
        assertTrue(departures(check(root)).getFirst().contains("end_of_line"), "a carriage return is reported");
    }

    @Test
    void passesATreeThatKeepsItsEditorconfig() {
        Path root = fixture("editorconfig-clean")
            .write(NOTES, "Notes.\n")
            .write("pom.xml", "<project>\n    <modelVersion>4.0.0</modelVersion>\n</project>\n")
            .commit(RECORDED)
            .root();
        EditorconfigCheck check = check(root);
        assertAll(
            () -> assertEquals(3, check.scanned(), "the .editorconfig, the notes and the pom are read"),
            () -> assertTrue(Verdicts.clean(check.findings()), () -> check.findings().toString())
        );
    }

    @Test
    void passesAFileNoSectionMatches() {
        Path root = new GitFixture("editorconfig-unmatched-file")
            .write(EDITORCONFIG, "root = true\n\n[*.java]\ninsert_final_newline = true\n")
            .write("Read.java", "class Read {}\n")
            .write(NOTES, "Notes")
            .commit(RECORDED)
            .root();
        assertTrue(Verdicts.clean(check(root).findings()), "a file with no section to answer to breaks none");
    }

    @Test
    void reportsATreeThatNoSectionReaches() {
        Path root = new GitFixture("editorconfig-unreached").write(NOTES, "Notes").commit(RECORDED).root();
        assertEquals(
            List.of(root.toString()), Verdicts.offences(check(root).findings(), "No .editorconfig section"),
            "where every file passes because nothing applies, no verdict was reached"
        );
    }

    @Test
    void neverReadsAFileGitIgnores() {
        Path root = fixture("editorconfig-ignored")
            .write(".gitignore", "node_modules/\n")
            .write("node_modules/kit/index.js", "export {};   ")
            .commit(RECORDED)
            .root();
        EditorconfigCheck check = check(root);
        assertAll(
            () -> assertEquals(2, check.scanned(), "the .editorconfig and the .gitignore are read, nothing else"),
            () -> assertTrue(Verdicts.clean(check.findings()), "an installed package is no committed file")
        );
    }

    @Test
    void readsAFileACommitCouldCarryThatGitDoesNotTrackYet() {
        Path root = fixture("editorconfig-untracked").commit(RECORDED).write(NOTES, "Notes").root();
        assertEquals(1, departures(check(root)).size(), "a file written since the last commit is judged as well");
    }

    @Test
    void leavesAFileARoleExemptsUnread() {
        Path root = fixture("editorconfig-exempt").write("table.tsv", "name\tvalue   ").commit(RECORDED).root();
        EditorconfigCheck check = new EditorconfigCheck(root, List.of(), relative -> relative.endsWith(".tsv"));
        assertAll(
            () -> assertEquals(1, check.scanned(), "only the .editorconfig is read"),
            () -> assertTrue(Verdicts.clean(check.findings()), "tab-separated data keeps its format")
        );
    }

    @Test
    void leavesAFileAGeneratorOwnsUnread() {
        Path root = fixture("editorconfig-generated").write("src/types.ts", "export {}").commit(RECORDED).root();
        EditorconfigCheck check = new EditorconfigCheck(root, List.of("src/types.ts"), _ -> false);
        assertAll(
            () -> assertEquals(1, check.generated(), "the generated file is counted"),
            () -> assertTrue(Verdicts.clean(check.findings()), "a generator writes its file as it writes it")
        );
    }

    @Test
    @SneakyThrows
    void leavesASymbolicLinkUnread() {
        GitFixture fixture = fixture("editorconfig-link").write("skills/kit/SKILL.md", "Kit.\n");
        Files.createSymbolicLink(fixture.root().resolve("kit"), Path.of("skills/kit"));
        Files.createSymbolicLink(fixture.root().resolve("notes"), Path.of("skills/kit/SKILL.md"));
        Path root = fixture.commit(RECORDED).root();
        EditorconfigCheck check = check(root);
        assertAll(
            () -> assertEquals(2, check.scanned(), "the .editorconfig and the file the links name are read"),
            () -> assertTrue(Verdicts.clean(check.findings()), "a link carries only the path it names")
        );
    }

    @Test
    void readsAFileInTheCharsetItsSectionDeclares() {
        byte[] latin = {'C', 'a', 'f', (byte) 0xE9, '.', '\n'};
        Path root = new GitFixture("editorconfig-charset")
            .write(EDITORCONFIG, EVERY_FILE + "\n[*.txt]\ncharset = latin1\n")
            .write(NOTES, latin)
            .commit(RECORDED)
            .root();
        assertTrue(Verdicts.clean(check(root).findings()), "a byte that is no UTF-8 is read in the declared charset");
    }

    private static GitFixture fixture(String name) {
        return new GitFixture(name).write(EDITORCONFIG, EVERY_FILE);
    }

    private static EditorconfigCheck check(Path root) {
        return new EditorconfigCheck(root, List.of(), _ -> false);
    }

    private static List<String> departures(EditorconfigCheck check) {
        List<Findings> findings = check.findings();
        return Verdicts.offences(findings, DEPARTURES);
    }
}
