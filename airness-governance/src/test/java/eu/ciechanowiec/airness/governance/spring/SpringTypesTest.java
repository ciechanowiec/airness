package eu.ciechanowiec.airness.governance.spring;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import eu.ciechanowiec.airness.governance.GitFixture;
import eu.ciechanowiec.airness.governance.java.JavaCode;
import eu.ciechanowiec.airness.governance.java.JavaSources;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

class SpringTypesTest {

    private static final List<Path> SOURCES = List.of(Path.of("src"));
    private static final String SOURCE = "src/main/java/sample/Account.java";
    private static final String MARKER = "theWordOnlyTheBodyHolds";
    private static final String LEDGER_ACCOUNT = """
        package sample;

        import other.Ledger;

        class Account {
        }
        """;
    private static final String ACCOUNT = """
        package sample;

        class Account {

            private static final String FIELD = "%s";
        }
        """.formatted(MARKER);

    @Test
    void namesADeclaredSourceByItsTypeAndItsPath() {
        assertEquals(
            "Account (%s)".formatted(SOURCE), declared().toString(),
            "what identifies a source is the type it declares and where it sits"
        );
    }

    @Test
    void keepsTheContentsOfASourceOutOfTheNameItIsPrintedBy() {
        assertFalse(
            declared().toString().contains(MARKER),
            "a diagnostic that names a source does not print the source"
        );
    }

    @Test
    void resolvesEachSpellingOfATypeAgainstItsSource() {
        SpringTypes.Declared source = source(LEDGER_ACCOUNT);
        assertAll(
            () -> assertEquals("sample.Account", source.qualifiedName(), "a type is named with its package"),
            () -> assertEquals("other.Ledger", source.resolve("Ledger"), "an import names the type"),
            () -> assertEquals("sample.Entry", source.resolve("Entry"), "anything else lies in the package"),
            () -> assertEquals("third.Book", source.resolve("third.Book"), "a qualified name names itself"),
            () -> assertEquals(
                "other.Ledger<sample.Entry>", source.resolve("Ledger < sample.Entry >"),
                "type arguments follow the resolved name as written, without blank space"
            )
        );
    }

    @Test
    void namesATypeInTheUnnamedPackageByItsSimpleName() {
        SpringTypes.Declared source = source("class Account {\n}\n");
        assertAll(
            () -> assertEquals("", source.packageName(), "the unnamed package has no name"),
            () -> assertEquals("Account", source.qualifiedName(), "the type is named alone"),
            () -> assertEquals("Entry", source.resolve("Entry"), "and so is a type beside it")
        );
    }

    private static SpringTypes.Declared source(String text) {
        return new SpringTypes.Declared(Path.of(SOURCE), "Account", JavaCode.blanked(text), text);
    }

    private static SpringTypes.Declared declared() {
        Path root = new GitFixture("declared-naming").write(SOURCE, ACCOUNT).root();
        return SpringTypes.over(root, JavaSources.under(root, SOURCES)).all().getFirst();
    }
}
