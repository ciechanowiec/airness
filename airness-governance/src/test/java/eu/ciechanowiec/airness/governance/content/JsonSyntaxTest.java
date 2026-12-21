package eu.ciechanowiec.airness.governance.content;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.Located;
import java.util.List;
import org.junit.jupiter.api.Test;

class JsonSyntaxTest {

    private static List<Located<String>> strict(String text) {
        return JsonSyntax.problems(text, false);
    }

    @Test
    void passesAValidDocument() {
        String text = """
            {
              "name": "app",
              "scripts": {"build": "tsc", "test": "vitest"},
              "files": [{"name": "a"}, {"name": "b"}],
              "private": true
            }
            """;
        assertEquals(List.of(), strict(text));
    }

    @Test
    void namesAKeyRepeatedAtTheTopLevelWithBothLines() {
        String text = """
            {
              "name": "app",
              "version": "1.0.0",
              "name": "other"
            }
            """;
        assertEquals(List.of(new Located<>(4, "duplicate key \"name\", first given at line 2")), strict(text));
    }

    @Test
    void namesAKeyRepeatedInANestedObject() {
        String text = """
            {
              "scripts": {
                "build": "tsc",
                "build": "vite build"
              }
            }
            """;
        assertEquals(List.of(new Located<>(4, "duplicate key \"build\", first given at line 3")), strict(text));
    }

    @Test
    void namesAKeyRepeatedInAnObjectOfAList() {
        String text = """
            [
              {"id": 1, "label": "a"},
              {"id": 2,
               "id": 3}
            ]
            """;
        assertEquals(List.of(new Located<>(4, "duplicate key \"id\", first given at line 3")), strict(text));
    }

    @Test
    void passesTheSameKeyInSiblingAndNestedObjects() {
        String text = """
            {"id": 1, "child": {"id": 2, "child": {"id": 3}}, "list": [{"id": 4}, {"id": 5}]}
            """;
        assertEquals(List.of(), strict(text));
    }

    @Test
    void readsAnEscapedKeyAsTheKeyItSpells() {
        String text = """
            {"name": 1, "n\\u0061me": 2}
            """;
        assertEquals(List.of(new Located<>(1, "duplicate key \"name\", first given at line 1")), strict(text));
    }

    @Test
    void namesEveryRepeatedKeyOfTheText() {
        String text = """
            {"a": 1, "a": 2,
             "b": {"c": 1, "c": 2}}
            """;
        assertEquals(2, strict(text).size(), () -> strict(text).toString());
    }

    @Test
    void refusesCommentsAndTrailingCommasInStrictJson() {
        String comment = """
            {
              // the name
              "name": "app"
            }
            """;
        String trailing = """
            {
              "name": "app",
            }
            """;
        List<Located<String>> commented = strict(comment);
        List<Located<String>> trailed = strict(trailing);
        assertEquals(List.of(2), commented.stream().map(Located::line).toList(), commented::toString);
        assertEquals(List.of(3), trailed.stream().map(Located::line).toList(), trailed::toString);
    }

    @Test
    void readsCommentsAndTrailingCommasWhereTheToolAcceptsThem() {
        String text = """
            {
              // line comment
              "compilerOptions": {
                /* block comment */
                "strict": true,
              },
              "include": ["src",],
            }
            """;
        assertEquals(List.of(), JsonSyntax.problems(text, true));
    }

    @Test
    void stillNamesARepeatedKeyWhereCommentsAreAccepted() {
        String text = """
            {
              // the options
              "compilerOptions": {"strict": true},
              "compilerOptions": {"strict": false}
            }
            """;
        assertEquals(
            List.of(new Located<>(4, "duplicate key \"compilerOptions\", first given at line 3")),
            JsonSyntax.problems(text, true)
        );
    }

    @Test
    void namesAMalformedDocumentAtTheLineOfItsError() {
        String text = """
            {
              "name": "app"
              "version": "1.0.0"
            }
            """;
        List<Located<String>> problems = strict(text);
        assertEquals(List.of(3), problems.stream().map(Located::line).toList(), problems::toString);
        assertTrue(problems.getFirst().value().startsWith("Unexpected character"), problems::toString);
    }

    @Test
    void namesAnObjectLeftOpenWithoutTheParserSource() {
        List<Located<String>> problems = strict("{\n  \"name\": \"app\"\n");
        assertEquals(1, problems.size(), problems::toString);
        assertTrue(problems.getFirst().value().contains("end-of-input"), problems::toString);
        assertFalse(problems.getFirst().value().contains("Source"), problems::toString);
    }

    @Test
    void namesASecondValueAfterTheFirst() {
        assertEquals(
            List.of(new Located<>(2, "a second value follows the first, and a JSON text holds one")),
            strict("{\"a\": 1}\n{\"b\": 2}\n")
        );
        assertEquals(
            List.of(new Located<>(1, "a second value follows the first, and a JSON text holds one")),
            strict("1 2")
        );
    }

    @Test
    void namesATextWithNoValue() {
        assertEquals(List.of(new Located<>(1, "holds no JSON value")), strict("\n"));
    }

    @Test
    void passesAScalarDocument() {
        assertEquals(List.of(), strict("\"text\"\n"));
    }
}
